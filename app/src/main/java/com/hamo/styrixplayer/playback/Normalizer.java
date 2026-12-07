package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;

import com.hamo.styrixplayer.data.Library;
import com.hamo.styrixplayer.data.Prefs;
import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.yt.YtTrack;

/**
 * Volume normalization: every local song is measured once (see {@link LoudnessAnalyzer}) and then
 * played with a gain that brings it to the target loudness, so quiet and loud songs sit at the
 * same level. Songs not measured yet play unchanged and get their gain as soon as the
 * measurement finishes.
 */
public final class Normalizer {

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Context app;
    private static ExoPlayer player;
    private static GainProcessor proc;
    private static final Player.Listener LISTENER = new Player.Listener() {
        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) { update(); }

        @Override
        public void onTimelineChanged(Timeline timeline, int reason) { update(); }
    };

    private Normalizer() {}

    public static boolean enabled(Context c) {
        return Prefs.getBool(c, Prefs.NORMALIZE, false);
    }

    public static int target(Context c) {
        return Prefs.getInt(c, Prefs.NORM_TARGET, -14);
    }

    /** Gain in dB for a song, 0 when off or not measured. */
    static float gainDbFor(Context c, @Nullable MediaItem item) {
        if (item == null || !enabled(c) || YtTrack.isYtId(item.mediaId)) return 0f;
        float lufs = LoudnessStore.lufs(c, item.mediaId);
        float peak = LoudnessStore.peak(c, item.mediaId);
        boolean quick = false;
        if (Float.isNaN(lufs)) {
            // not fully measured: use the quick estimate, with boosting kept small
            lufs = LoudnessStore.quickLufs(c, item.mediaId);
            peak = LoudnessStore.quickPeak(c, item.mediaId);
            quick = true;
            if (Float.isNaN(lufs)) return 0f;
        }
        float g = target(c) - lufs;
        final float peakDb = (float) (20 * Math.log10(Math.max(peak, 1e-4f)));
        g = Math.min(g, -peakDb + 2f);          // the soft limiter takes care of the last 2 dB
        return Math.max(-15f, Math.min(quick ? 3f : 12f, g));
    }

    public static void bindMain(Context c, ExoPlayer p, @Nullable GainProcessor gp) {
        release();
        app = c.getApplicationContext();
        player = p;
        proc = gp;
        p.addListener(LISTENER);
        update();
    }

    public static void release() {
        if (player != null) player.removeListener(LISTENER);
        player = null;
        proc = null;
    }

    /** Re-reads the setting and the measurements (call after a change in Settings). */
    public static void refresh() {
        UI.post(Normalizer::update);
    }

    private static void update() {
        final ExoPlayer p = player;
        final GainProcessor g = proc;
        if (p == null || g == null || app == null) return;
        g.setGainDb(gainDbFor(app, p.getCurrentMediaItem()), false);
        if (!enabled(app)) return;
        startLibraryScan();
        // measure this song and the next few, so their gain is ready before they play
        final int cur = p.getCurrentMediaItemIndex();
        for (int k = 0; k < 4 && cur + k < p.getMediaItemCount(); k++) {
            measure(p.getMediaItemAt(cur + k));
        }
    }

    private static void measure(MediaItem it) {
        if (it.localConfiguration == null || YtTrack.isYtId(it.mediaId)) return;
        LoudnessAnalyzer.enqueue(app, it.mediaId, it.localConfiguration.uri, LoudnessAnalyzer.SOON,
                () -> UI.post(Normalizer::update));
    }

    private static boolean scanStarted;

    /** Once per run, with normalization on: measure the rest of the library quietly in the background. */
    private static void startLibraryScan() {
        if (scanStarted || app == null) return;
        scanStarted = true;
        final Context a = app;
        new Thread(() -> analyzeAll(a), "loudness-scan").start();
    }

    /** Measures the whole library in the background. */
    public static void analyzeAll(Context c) {
        final Context a = c.getApplicationContext();
        Library.ensureLoaded(a);
        for (Song s : Library.all()) {
            LoudnessAnalyzer.enqueue(a, String.valueOf(s.id), s.uri, LoudnessAnalyzer.BACKGROUND, null);
        }
    }

    public static int analyzed(Context c) {
        return LoudnessStore.count(c);
    }

    public static int pending() {
        return LoudnessAnalyzer.pending();
    }
}
