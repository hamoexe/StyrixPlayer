package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.hamo.styrixplayer.data.Db;
import com.hamo.styrixplayer.data.Prefs;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps the listening history: for every song, how long it really played. A listen of at least
 * five seconds is saved; it counts as a "play" after 30 seconds or half of the song (4 minutes at
 * most), like scrobbling services count.
 */
public final class StatsTracker implements Player.Listener {

    private final Context ctx;
    private final Player player;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    @Nullable private MediaItem cur;
    private long listened;
    private long since = -1;
    private long startedAt;
    private long duration;

    public StatsTracker(Context ctx, Player player) {
        this.ctx = ctx.getApplicationContext();
        this.player = player;
        begin(player.getCurrentMediaItem());
        if (player.isPlaying()) since = SystemClock.elapsedRealtime();
    }

    private void pause() {
        if (since >= 0) {
            listened += SystemClock.elapsedRealtime() - since;
            since = -1;
        }
    }

    private void begin(@Nullable MediaItem item) {
        cur = item;
        listened = 0;
        since = player.isPlaying() ? SystemClock.elapsedRealtime() : -1;
        startedAt = System.currentTimeMillis();
        final long d = player.getDuration();
        duration = d == androidx.media3.common.C.TIME_UNSET || d < 0 ? 0 : d;
    }

    /** Saves the listen that just ended (if it was long enough). */
    private void flush() {
        pause();
        final MediaItem it = cur;
        final long ms = listened;
        cur = null;
        listened = 0;
        if (it == null || ms < 5000 || !Prefs.getBool(ctx, Prefs.STATS, true)) return;
        final long need = Math.min(240_000L, duration > 0 ? Math.max(30_000L, duration / 2) : 30_000L);
        final boolean counted = ms >= need;
        final String id = it.mediaId;
        final CharSequence t = it.mediaMetadata.title, a = it.mediaMetadata.artist, al = it.mediaMetadata.albumTitle;
        final long at = startedAt, dur = duration;
        io.execute(() -> {
            try {
                Db.get(ctx).addPlay(id, t == null ? null : t.toString(), a == null ? null : a.toString(),
                        al == null ? null : al.toString(), at, ms, dur, counted);
            } catch (Throwable ignored) {
                // stats must never get in the way of playback
            }
        });
    }

    @Override
    public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
        flush();
        begin(item);
    }

    @Override
    public void onIsPlayingChanged(boolean isPlaying) {
        if (isPlaying) {
            if (since < 0) since = SystemClock.elapsedRealtime();
            if (cur == null) begin(player.getCurrentMediaItem());
        } else {
            pause();
        }
    }

    /** The service is going away: save what is open. */
    public void release() {
        flush();
        io.shutdown();
    }
}
