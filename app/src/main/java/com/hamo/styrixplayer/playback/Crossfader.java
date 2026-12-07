package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import com.hamo.styrixplayer.data.Prefs;

/**
 * Crossfade between songs. The main player keeps the queue; a second "tail" player plays the
 * song that is fading out. It shares the main audio session (so the equalizer applies) and gets
 * its own reverb.
 *
 * Natural end: a few seconds before the end the tail loads the last part of the song, starts
 * silently in sync with the main player, and when the fade point is reached the main player jumps
 * to the next song while the two are blended (equal-power curve). Because the tail is already
 * playing, there is no gap.
 *
 * Skip: when the user skips after playing a song for a few seconds, the tail continues the old
 * song from where it was while the new one fades in. A skip during a running fade lets that fade
 * ride on. If anything is not ready in time, the normal gapless/plain change plays instead.
 */
@UnstableApi
public final class Crossfader implements Player.Listener {

    private static final int IDLE = 0, PREP = 1, RUN = 2, FADING = 3, SKIP = 4, SKIP_PRE = 5;
    /** The tail starts this long before the fade point so its audio output is warm. */
    private static final long PRE_MS = 1400;
    /** A skip only crossfades if the old song was played at least this long. */
    private static final long MIN_PLAYED_MS = 3000;
    /** How long before the fade starts the tail player begins loading. */
    private static final long LEAD_MS = 4000;

    private final Context ctx;
    private final ExoPlayer main;
    private final DataSource.Factory upstream;
    private final AudioRenderers renderers;
    private long skipWait;       // uptime when a skip fade started waiting for the tail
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
    private Runnable pendingSkip; // the user's skip, held back until the tail is ready
    private long preStart;
    private boolean preSeeked;
    private long lastSync;
    private int syncs;
    /** How far ahead the tail is seeked on a skip, to cover its start-up delay. Learns on its own. */
    private static long ahead = 80;
    private long calPos = -1, calAt;   // check the tail's lag a moment after a skip takeover
    private boolean seeked;      // natural fade: main already jumped to the next song

    private static final StringBuilder LOG = new StringBuilder();

    /** Last crossfade events, for the "Crossfade log" row in Settings. */
    public static synchronized String log() {
        return LOG.length() == 0 ? "Nothing yet. Play with crossfade on, then open this again." : LOG.toString();
    }

    private void note(String what) {
        synchronized (LOG) {
            LOG.append(String.format(java.util.Locale.US, "%tT.%<tL %s\n", System.currentTimeMillis(), what));
            if (LOG.length() > 6000) LOG.delete(0, LOG.length() - 4000);
        }
    }

    private String st(ExoPlayer p) {
        return p == null ? "none" : "st" + p.getPlaybackState() + " pos" + p.getCurrentPosition()
                + (p.isPlaying() ? " playing" : " idle");
    }

    Crossfader(Context ctx, ExoPlayer main, DataSource.Factory upstream, AudioAttributes attrs,
              AudioRenderers renderers) {
        this.renderers = renderers;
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
        return fadeMs(ctx);
    }

    /** Crossfade length in ms (0 = off). Reads the old seconds setting if the new one was never set. */
    public static long fadeMs(Context c) {
        int ms = Prefs.getInt(c, Prefs.CROSSFADE_MS, -1);
        return ms >= 0 ? ms : Prefs.getInt(c, Prefs.CROSSFADE, 0) * 1000L;
    }

    private void later(long ms) {
        h.removeCallbacks(tick);
        h.postDelayed(tick, ms);
    }

    private void step() {
        h.removeCallbacks(tick);
        if (state == FADING) { fadeStep(); return; }
        if (state == SKIP) { skipStep(); return; }
        if (state == SKIP_PRE) { preStep(); return; }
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
        if (state == PREP || state == RUN) { prepStep(); return; }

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
        note("prepare tail for " + cur.mediaId + " dur" + dur + " fadePos" + fadePos);
        ExoPlayer t = newTail(cur, Math.max(0, fadePos - PRE_MS), () -> {
            if (state == PREP || state == RUN) { skipKey = key; cancel(); }
        });
        if (t == null) { skipKey = key; cancel(); return; }
        state = PREP;
        later(40);
    }

    /** Builds the tail player on the main audio session, paused and silent. Null on failure. */
    private ExoPlayer newTail(MediaItem item, long posMs, Runnable onError) {
        try {
            ExoPlayer t = new ExoPlayer.Builder(ctx, renderers)
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(upstream))
                    .setAudioAttributes(attrs, false)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .build();
            t.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(PlaybackException error) {
                    if (t != tail) return;
                    if (state == FADING) { dropTail(); return; }
                    onError.run();
                }
            });
            if (renderers.lastGain != null) renderers.lastGain.setGainDb(Normalizer.gainDbFor(ctx, item), true);
            t.setAudioSessionId(main.getAudioSessionId());
            t.setVolume(0f);
            t.setPlaybackParameters(main.getPlaybackParameters());
            t.setMediaItem(item, posMs);
            t.prepare();
            tail = t;
            return t;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void dropTail() {
        if (tail != null) {
            try { tail.release(); } catch (RuntimeException ignored) { }
            tail = null;
        }
    }

    private void prepStep() {
        if (tail == null) { cancel(); return; }
        long pos = main.getCurrentPosition();
        if (state == PREP) {
            if (pos < startPos - PRE_MS) { later(40); return; }
            if (tail.getPlaybackState() != Player.STATE_READY) {
                abortCurrent();
                return;
            }
            tail.play(); // still silent, runs in sync with the main player
            lastSync = SystemClock.uptimeMillis();
            syncs = 0;
            note("tail started: main " + st(main) + " tail " + st(tail));
            state = RUN;
        }
        long now = SystemClock.uptimeMillis();
        // While still silent, line the tail up with the main player (it starts a little late).
        if (pos < startPos - 350 && syncs < 4 && now - lastSync > 300
                && tail.getPlaybackState() == Player.STATE_READY) {
            long drift = pos - tail.getCurrentPosition();
            lastSync = now;
            if (Math.abs(drift) > 15) {
                syncs++;
                note("sync: tail behind by " + drift + "ms");
                tail.seekTo(Math.max(0, tail.getCurrentPosition() + drift + 70));
            }
        }
        if (pos < startPos) { later(20); return; }
        if (tail.getPlaybackState() != Player.STATE_READY) {
            if (pos > startPos + 300) abortCurrent(); else later(10);
            return;
        }
        note("handoff: main pos" + pos + " tail pos" + tail.getCurrentPosition());
        startFade(true);
    }

    private void abortCurrent() {
        MediaItem cur = main.getCurrentMediaItem();
        if (cur != null) skipKey = cur.mediaId + "#" + main.getCurrentMediaItemIndex();
        cancel();
    }

    /** Starts the blend. natural: the main player jumps to the next song as well. */
    private void startFade(boolean natural) {
        long xf = fadeMs();
        fadeLen = natural ? xf : Math.min(xf, Math.max(0, tail.getDuration() == C.TIME_UNSET
                ? xf : tail.getDuration() - tail.getCurrentPosition() - 200));
        if (fadeLen < 500) { cancel(); return; }
        // The old song keeps sounding from the tail first; the main player jumps to the next
        // song a moment later, while it is already silent, so the jump cannot be heard.
        fadeStart = SystemClock.uptimeMillis() + (natural ? 150 : 0);
        ignoreUntil = fadeStart + 1500;
        seeked = !natural;
        state = FADING;
        tail.setVolume(1f);
        if (tail.getPlaybackState() == Player.STATE_READY && !tail.isPlaying()) tail.play();
        main.setVolume(0f);
        note((natural ? "fade" : "skip fade") + " " + fadeLen + "ms: main " + st(main) + " tail " + st(tail));
        fadeStep();
    }

    /**
     * Called before the user changes song. The old song keeps playing while the tail loads it at
     * the same spot; when the tail is ready, it takes over the old song (fading out) and only then
     * is the skip done, so there is no silence. Returns true if it took the skip over: it then
     * runs doIt itself. False means do the skip right away.
     */
    public boolean beforeSkip(Runnable doIt) {
        if (!Prefs.getBool(ctx, Prefs.XF_SKIP, false)) return false;
        if (state == SKIP_PRE) {
            Runnable r = pendingSkip;
            cancel();
            if (r != null) r.run();
            return false;
        }
        if (state == PREP || state == RUN) cancel();
        if (state != IDLE) return false;
        MediaItem cur = main.getCurrentMediaItem();
        if (fadeMs() <= 0 || cur == null || !main.getPlayWhenReady() || !main.isPlaying()
                || main.isCurrentMediaItemLive() || main.getCurrentPosition() < MIN_PLAYED_MS) return false;
        if (newTail(cur, main.getCurrentPosition(), () -> { if (state == SKIP_PRE) abortPre(); }) == null) return false;
        pendingSkip = doIt;
        preStart = SystemClock.uptimeMillis();
        preSeeked = false;
        state = SKIP_PRE;
        later(20);
        return true;
    }

    private void abortPre() {
        Runnable r = pendingSkip;
        pendingSkip = null;
        ignoreUntil = SystemClock.uptimeMillis() + 1500; // plain skip, no second attempt
        note("skip fade aborted: tail " + st(tail));
        cancel();
        if (r != null) r.run();
    }

    private void preStep() {
        if (tail == null || !main.getPlayWhenReady()) { abortPre(); return; }
        long now = SystemClock.uptimeMillis();
        if (now - preStart > 900) { abortPre(); return; }
        if (tail.getPlaybackState() != Player.STATE_READY) { later(15); return; }
        if (!preSeeked) {
            // catch up with the main player, which kept playing while the tail loaded
            preSeeked = true;
            tail.seekTo(main.getCurrentPosition() + ahead);
            later(10);
            return;
        }
        Runnable r = pendingSkip;
        pendingSkip = null;
        ignoreUntil = now + 1500;
        state = SKIP;
        calPos = main.getCurrentPosition();
        calAt = now;
        startFade(false);
        if (r != null) r.run();
    }

    private void skipStep() {
        if (tail == null || !main.getPlayWhenReady()) { cancel(); return; }
        if (tail.getPlaybackState() == Player.STATE_READY) {
            tail.play();
            startFade(false);
            return;
        }
        if (SystemClock.uptimeMillis() - skipWait > 1500) { cancel(); return; }
        later(30);
    }

    private void startSkipFade(MediaItem old, long oldPos) {
        long xf = fadeMs();
        if (xf <= 0) return;
        ExoPlayer t = newTail(old, oldPos + 200, () -> { if (state == SKIP) cancel(); });
        if (t == null) return;
        main.setVolume(0f);
        skipWait = SystemClock.uptimeMillis();
        state = SKIP;
        later(30);
    }

    private void fadeStep() {
        h.removeCallbacks(tick);
        if (!main.getPlayWhenReady()) { cancel(); return; }
        if (tail != null && tail.getPlaybackState() == Player.STATE_ENDED) dropTail();
        long now = SystemClock.uptimeMillis();
        if (calPos >= 0 && tail != null && now - calAt >= 350) {
            long lag = calPos + (now - calAt) - tail.getCurrentPosition();
            ahead = Math.max(0, Math.min(500, ahead + lag * 2 / 3));
            note("skip: tail lag " + lag + "ms, next seek-ahead " + ahead + "ms");
            calPos = -1;
        }
        if (!seeked && now >= fadeStart) {
            seeked = true;
            main.seekToNextMediaItem();
            note("main jumped to next song");
        }
        float t = (now - fadeStart) / (float) Math.max(1, fadeLen);
        if (t >= 1f) { note("fade done: main " + st(main) + " tail " + st(tail)); cancel(); return; }
        float[] g = gains(t);
        main.setVolume(g[0]);
        if (tail != null) tail.setVolume(g[1]);
        later(30);
    }

    /** Drops the tail player and puts the main volume back. */
    private void cancel() {
        h.removeCallbacks(tick);
        calPos = -1;
        state = IDLE;
        pendingSkip = null;
        dropTail();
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
        if (state == FADING || state == SKIP) return; // let a running fade ride on
        if (state != IDLE) cancel();
        skipKey = "";
        boolean otherSong = oldPosition.mediaItemIndex != newPosition.mediaItemIndex
                || (oldPosition.mediaItem != null && newPosition.mediaItem != null
                && !oldPosition.mediaItem.mediaId.equals(newPosition.mediaItem.mediaId));
        if (reason == Player.DISCONTINUITY_REASON_SEEK && otherSong && fadeMs() > 0
                && Prefs.getBool(ctx, Prefs.XF_SKIP, false)
                && oldPosition.positionMs >= MIN_PLAYED_MS && main.getPlayWhenReady()
                && oldPosition.mediaItem != null) {
            startSkipFade(oldPosition.mediaItem, oldPosition.positionMs);
        }
    }

    @Override
    public void onTimelineChanged(Timeline timeline, int reason) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && (state == PREP || state == RUN)) cancel();
    }

    @Override
    public void onPlaybackParametersChanged(PlaybackParameters p) {
        if (state == PREP || state == RUN) cancel();
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {
        if (state == PREP || state == RUN) cancel();
    }

    @Override
    public void onShuffleModeEnabledChanged(boolean enabled) {
        if (state == PREP || state == RUN) cancel();
    }
}
