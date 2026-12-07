package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import com.hamo.styrixplayer.data.Prefs;

/**
 * Crossfade between songs. The main player keeps the queue. A few seconds before a song ends, a
 * second player is prepared on the tail of that song. When the tail starts, the main player jumps
 * to the next song and the two are blended with an equal-power curve (old one out, new one in).
 * If anything is not ready in time, nothing special happens and the normal gapless change plays.
 *
 * The fading-out tail runs on its own audio session, so the equalizer, reverb and visualizer
 * do not apply to it.
 */
@UnstableApi
final class Crossfader implements Player.Listener {

    private static final int IDLE = 0, PREP = 1, FADING = 2;
    /** How long before the fade starts the tail player begins loading. */
    private static final long LEAD_MS = 4000;

    private final Context ctx;
    private final ExoPlayer main;
    private final DataSource.Factory upstream;
    private final AudioAttributes attrs;
    private final Handler h = new Handler(Looper.getMainLooper());

    private ExoPlayer tail;
    private int state = IDLE;
    private long startPos;       // position in the old song where the fade starts
    private long fadeStart;      // uptime when the fade began
    private long fadeLen;        // fade length in ms
    private long ignoreUntil;    // our own seek must not cancel the fade
    private String skipKey = ""; // song we gave up on, so we do not retry it in a loop

    private final Runnable tick = this::step;

    Crossfader(Context ctx, ExoPlayer main, DataSource.Factory upstream, AudioAttributes attrs) {
        this.ctx = ctx.getApplicationContext();
        this.main = main;
        this.upstream = upstream;
        this.attrs = attrs;
        main.addListener(this);
        step();
    }

    /** Equal-power gain pair for progress t in [0,1]: {incoming, outgoing}. */
    static float[] gains(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return new float[]{(float) Math.sin(c * Math.PI / 2), (float) Math.cos(c * Math.PI / 2)};
    }

    private long fadeMs() {
        return Prefs.getInt(ctx, Prefs.CROSSFADE, 0) * 1000L;
    }

    private void later(long ms) {
        h.removeCallbacks(tick);
        h.postDelayed(tick, ms);
    }

    private void step() {
        h.removeCallbacks(tick);
        if (state == FADING) { fadeStep(); return; }
        if (!main.getPlayWhenReady()) {
            if (state == PREP) cancel();
            return; // restarts from onPlayWhenReadyChanged
        }
        long xf = fadeMs();
        if (xf <= 0) {
            if (state == PREP) cancel();
            later(1000);
            return;
        }
        if (state == PREP) { prepStep(); return; }

        MediaItem cur = main.getCurrentMediaItem();
        long dur = main.getDuration();
        if (cur == null || dur == C.TIME_UNSET || main.isCurrentMediaItemLive()
                || main.getRepeatMode() == Player.REPEAT_MODE_ONE
                || main.getNextMediaItemIndex() == C.INDEX_UNSET
                || dur < 2 * xf + LEAD_MS || !main.isPlaying()) {
            later(500);
            return;
        }
        String key = cur.mediaId + "#" + main.getCurrentMediaItemIndex();
        if (key.equals(skipKey)) { later(500); return; }
        float speed = Math.max(0.1f, main.getPlaybackParameters().speed);
        long fadePos = dur - (long) (xf * speed);
        long pos = main.getCurrentPosition();
        long remainingWall = (long) ((dur - pos) / speed);
        if (remainingWall > xf + LEAD_MS) { later(Math.min(1000, Math.max(100, remainingWall - xf - LEAD_MS))); return; }
        if (pos >= fadePos) { skipKey = key; later(500); return; } // user jumped into the last seconds

        startPos = fadePos;
        try {
            tail = new ExoPlayer.Builder(ctx)
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(upstream))
                    .setAudioAttributes(attrs, false)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .build();
            tail.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    if (state == PREP) { skipKey = key; cancel(); }
                    else if (state == FADING) finishFade();
                }
            });
            tail.setVolume(0f);
            tail.setPlaybackParameters(main.getPlaybackParameters());
            tail.setMediaItem(cur, startPos);
            tail.prepare();
            state = PREP;
            later(80);
        } catch (RuntimeException e) {
            skipKey = key;
            cancel();
        }
    }

    private void prepStep() {
        if (tail == null) { cancel(); return; }
        if (main.getCurrentPosition() < startPos) { later(80); return; }
        if (tail.getPlaybackState() != Player.STATE_READY) {
            MediaItem cur = main.getCurrentMediaItem();
            if (cur != null) skipKey = cur.mediaId + "#" + main.getCurrentMediaItemIndex();
            cancel();
            return;
        }
        fadeLen = fadeMs();
        fadeStart = SystemClock.uptimeMillis();
        ignoreUntil = fadeStart + 1500;
        state = FADING;
        tail.setVolume(1f);
        tail.play();
        main.setVolume(0f);
        main.seekToNextMediaItem();
        fadeStep();
    }

    private void fadeStep() {
        h.removeCallbacks(tick);
        if (tail == null || !main.getPlayWhenReady()
                || tail.getPlaybackState() == Player.STATE_ENDED) {
            finishFade();
            return;
        }
        float t = (SystemClock.uptimeMillis() - fadeStart) / (float) Math.max(1, fadeLen);
        if (t >= 1f) { finishFade(); return; }
        float[] g = gains(t);
        main.setVolume(g[0]);
        tail.setVolume(g[1]);
        later(40);
    }

    private void finishFade() { cancel(); }

    /** Drops the tail player and puts the main volume back. */
    private void cancel() {
        h.removeCallbacks(tick);
        state = IDLE;
        if (tail != null) {
            try { tail.release(); } catch (RuntimeException ignored) { }
            tail = null;
        }
        main.setVolume(1f);
        if (main.getPlayWhenReady()) later(500);
    }

    void release() {
        h.removeCallbacksAndMessages(null);
        main.removeListener(this);
        state = IDLE;
        if (tail != null) {
            try { tail.release(); } catch (RuntimeException ignored) { }
            tail = null;
        }
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (state == IDLE && playWhenReady) step();
    }

    @Override
    public void onIsPlayingChanged(boolean isPlaying) {
        if (state == IDLE && isPlaying) step();
    }

    @Override
    public void onPositionDiscontinuity(Player.PositionInfo oldPosition,
                                        Player.PositionInfo newPosition, int reason) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK
                && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) return;
        if (SystemClock.uptimeMillis() < ignoreUntil) return;
        if (state != IDLE) cancel();
        skipKey = "";
    }

    @Override
    public void onTimelineChanged(Timeline timeline, int reason) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && state == PREP) cancel();
    }

    @Override
    public void onPlaybackParametersChanged(androidx.media3.common.PlaybackParameters p) {
        if (state == PREP) cancel();
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {
        if (state == PREP) cancel();
    }

    @Override
    public void onShuffleModeEnabledChanged(boolean enabled) {
        if (state == PREP) cancel();
    }
}
