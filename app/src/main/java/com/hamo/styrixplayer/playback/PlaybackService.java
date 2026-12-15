package com.hamo.styrixplayer.playback;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.MediaSession;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionResult;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Db;
import com.hamo.styrixplayer.data.Prefs;
import com.hamo.styrixplayer.ui.MainActivity;
import com.hamo.styrixplayer.yt.NpDownloader;
import com.hamo.styrixplayer.yt.YtStreams;
import com.hamo.styrixplayer.yt.YtTrack;

import java.io.IOException;

/**
 * Owns the player. Media3 provides the notification, lock screen controls and
 * headset buttons. The service also owns the sleep timer, saves the session for
 * "resume", and applies per-track speed.
 */
public class PlaybackService extends MediaLibraryService {

    /** Heart and download buttons in the media notification. */
    private static final String ACTION_FAV = "com.hamo.styrixplayer.NOTIF_FAV";
    private static final String ACTION_DL = "com.hamo.styrixplayer.NOTIF_DL";
    private static final SessionCommand FAV_COMMAND = new SessionCommand(ACTION_FAV, Bundle.EMPTY);
    private static final SessionCommand DL_COMMAND = new SessionCommand(ACTION_DL, Bundle.EMPTY);
    private static PlaybackService instance;
    private com.google.common.collect.ImmutableList<androidx.media3.session.CommandButton> layout =
            com.google.common.collect.ImmutableList.of();
    private String layoutKey = "";

    /** Re-reads heart / download state (call after a like or favorite changes elsewhere). */
    public static void refreshButtons() {
        final PlaybackService s = instance;
        if (s != null) s.scheduleLayout();
    }


    public static final String ACTION_SLEEP_TIMER = "com.hamo.styrixplayer.SLEEP_TIMER";
    public static final String EXTRA_MINUTES = "minutes";

    private static final SessionCommand SLEEP_COMMAND =
            new SessionCommand(ACTION_SLEEP_TIMER, Bundle.EMPTY);

    private MediaLibraryService.MediaLibrarySession mediaSession;
    /** The song list a car browser opened last (a tapped song is sent without it). */
    private volatile String lastBrowseCtx;
    private StatsTracker statsTracker;
    private final java.util.concurrent.ExecutorService browseExec =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private ExoPlayer player;
    private Crossfader crossfader;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable sleepRunnable = new Runnable() {
        @Override
        public void run() {
            if (player != null) player.pause();
        }
    };

    private final Runnable saveTicker = new Runnable() {
        @Override
        public void run() {
            saveResume();
            handler.postDelayed(this, 10_000);
        }
    };

    private int ytRetries;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onAudioSessionIdChanged(int audioSessionId) {
            EqEngine.attach(PlaybackService.this, audioSessionId);
        }


        /**
         * A stream that dies mid-song (expired or refused link, dropped connection) is retried
         * from the same spot with a fresh link; after three tries the song is skipped.
         */
        @Override
        public void onPlayerError(androidx.media3.common.PlaybackException error) {
            MediaItem cur = player.getCurrentMediaItem();
            if (cur == null || !YtTrack.isYtId(cur.mediaId)) return;
            YtStreams.forget(cur.mediaId.substring(YtTrack.ID_PREFIX.length()));
            if (ytRetries++ < 3) {
                long pos = Math.max(0, player.getCurrentPosition());
                player.seekTo(player.getCurrentMediaItemIndex(), pos);
                player.prepare();
                player.play();
            } else if (player.hasNextMediaItem()) {
                ytRetries = 0;
                player.seekToNextMediaItem();
                player.prepare();
                player.play();
            }
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
            ytRetries = 0;
            carLine = "";
            carLyricsId = "";
            loadCarLyrics();
            scheduleLayout();
            applyTrackSpeed(item);
            saveResume();
            pushWidget();
        }

        @Override
        public void onMediaMetadataChanged(androidx.media3.common.MediaMetadata metadata) {
            pushWidget();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            pushWidget();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            if (isPlaying && !carControllers.isEmpty()) loadCarLyrics();
            handler.removeCallbacks(saveTicker);
            if (isPlaying) handler.postDelayed(saveTicker, 10_000);
            else saveResume();
            pushWidget();
        }

        @Override
        public void onTimelineChanged(Timeline timeline, int reason) {
            saveResume();
            pushWidget();
        }

        @Override
        public void onPositionDiscontinuity(Player.PositionInfo o, Player.PositionInfo n, int reason) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) pushWidget();
        }

        @Override
        public void onShuffleModeEnabledChanged(boolean enabled) {
            saveResume();
            pushWidget();
        }

        @Override
        public void onRepeatModeChanged(int repeatMode) {
            saveResume();
            pushWidget();
        }
    };

    // ---- lyrics line for Android Auto (shown as the song title while a car is connected) ----

    private final java.util.Set<MediaSession.ControllerInfo> carControllers =
            java.util.Collections.synchronizedSet(new java.util.HashSet<MediaSession.ControllerInfo>());
    private final java.util.concurrent.ExecutorService lyricsExec =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.CopyOnWriteArrayList<Player.Listener> sessionListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private androidx.media3.common.ForwardingPlayer sessionPlayerRef;
    private volatile java.util.List<com.hamo.styrixplayer.lyrics.LrcParser.Line> carLines =
            new java.util.ArrayList<>();
    private volatile long carOffset;
    private volatile String carLine = "";
    private String carLyricsId = "";

    private static boolean isCarController(MediaSession.ControllerInfo c) {
        final String pkg = c.getPackageName();
        return pkg.startsWith("com.google.android.projection") || pkg.contains("gearhead")
                || pkg.contains("autosimulator") || pkg.startsWith("com.google.android.apps.automotive");
    }

    private boolean carLyricsOn() {
        return !carControllers.isEmpty() && Prefs.getBool(this, Prefs.CAR_LYRICS, true);
    }

    private void setCarLine(String t) {
        if (t == null) t = "";
        if (t.equals(carLine)) return;
        carLine = t;
        final androidx.media3.common.ForwardingPlayer sp = sessionPlayerRef;
        if (sp == null) return;
        for (Player.Listener l : sessionListeners) l.onMediaMetadataChanged(sp.getMediaMetadata());
    }

    /** Fetches (cache first) the lyrics of the playing song when a car is connected. */
    private void loadCarLyrics() {
        if (!carLyricsOn() || player == null) return;
        final MediaItem it = player.getCurrentMediaItem();
        if (it == null) return;
        final String id = it.mediaId;
        if (id.equals(carLyricsId)) {
            handler.removeCallbacks(carTick);
            handler.post(carTick);
            return;
        }
        carLyricsId = id;
        carLines = new java.util.ArrayList<>();
        setCarLine("");
        long parsed;
        try {
            parsed = Long.parseLong(id);
        } catch (NumberFormatException e) {
            parsed = -2L - Math.abs((long) id.hashCode());
        }
        final long songId = parsed;
        final androidx.media3.common.MediaMetadata md = it.mediaMetadata;
        final String t = md.title != null ? md.title.toString() : "";
        final String a = md.artist != null ? md.artist.toString() : "";
        final String al = md.albumTitle != null ? md.albumTitle.toString() : "";
        final com.hamo.styrixplayer.data.Song sg = com.hamo.styrixplayer.data.Library.get(songId);
        long d = sg != null ? sg.durationMs : player.getDuration();
        final long durMs = d == C.TIME_UNSET || d < 0 ? 0 : d;
        final android.content.Context app = getApplicationContext();
        com.hamo.styrixplayer.lyrics.LyricsRepo.wanted = songId;
        lyricsExec.execute(() -> {
            com.hamo.styrixplayer.lyrics.Lyrics l;
            try {
                l = sg != null
                        ? com.hamo.styrixplayer.lyrics.LyricsRepo.load(app, songId, sg, durMs, false)
                        : com.hamo.styrixplayer.lyrics.LyricsRepo.load(app, songId, t, a, al, durMs, false);
            } catch (Throwable e) {
                return;
            }
            final com.hamo.styrixplayer.lyrics.Lyrics res = l;
            handler.post(() -> {
                if (!id.equals(carLyricsId) || res == null
                        || res.state != com.hamo.styrixplayer.lyrics.Lyrics.State.SYNCED) return;
                carLines = res.lines;
                carOffset = res.offsetMs;
                handler.removeCallbacks(carTick);
                handler.post(carTick);
            });
        });
    }

    private final Runnable carTick = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            if (!carLyricsOn()) {
                setCarLine("");
                return;
            }
            final java.util.List<com.hamo.styrixplayer.lyrics.LrcParser.Line> ls = carLines;
            if (!ls.isEmpty()) {
                final int i = com.hamo.styrixplayer.lyrics.LrcParser.indexAt(ls,
                        player.getCurrentPosition() + 200 - carOffset);
                final String txt = i >= 0 ? ls.get(i).text : "";
                setCarLine(txt == null ? "" : txt.trim());
                if (player.isPlaying()) handler.postDelayed(this, 400);
            }
        }
    };

    /** Tells the home-screen widget what is playing (a short delay merges bursts of changes). */
    private final Runnable widgetPush = () -> {
        PlayerWidget.push(this, player, currentFav());
        handler.removeCallbacks(this.widgetTick);
        if (player != null && player.isPlaying()) handler.postDelayed(this.widgetTick, 1000);
    };
    private final Runnable widgetTick = new Runnable() {
        @Override public void run() {
            PlayerWidget.tick(PlaybackService.this, player);
            if (player != null && player.isPlaying()) handler.postDelayed(this, 1000);
        }
    };

    private boolean currentFav() {
        final String yt = currentYtId();
        if (yt != null) return com.hamo.styrixplayer.yt.YtLikes.isLiked(this, yt);
        final long id = currentLocalId();
        return id >= 0 && Db.get(this).isFavorite(id);
    }

    /** A widget button press (main thread). Does nothing when the service is not running. */
    public static void widgetAction(String what) {
        final PlaybackService s = instance;
        if (s == null || s.player == null || what == null) return;
        s.runAction(what);
    }

    /** Applies the "skip silence" setting to the running player (Settings calls this). */
    public static void refreshSkipSilence() {
        final PlaybackService s = instance;
        if (s == null || s.player == null) return;
        s.handler.post(() -> {
            if (s.player != null) s.player.setSkipSilenceEnabled(Prefs.getBool(s, Prefs.SKIP_SILENCE, false));
        });
    }

    // ----- No interruptions mode -----
    // Audio focus is not requested, so other apps and notifications can't pause or duck the music.
    // It still pauses when the headphones it was playing on are taken out (and continues when the same
    // ones come back) and while the phone is ringing or in a call (continues when that ends).
    private static final long REJOIN_MS = 15L * 60 * 1000;
    private androidx.media3.common.AudioAttributes mediaAttrs;
    private boolean noInt, noIntInit;
    private boolean pausedByCall, inCall, callOverride;
    private String pausedForDevice;
    private long pausedForDeviceAt;
    private android.media.AudioDeviceCallback noIntDevices;

    private final Player.Listener noIntListener = new Player.Listener() {
        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            if (!playWhenReady) return;
            pausedByCall = false;
            pausedForDevice = null;
            if (inCall) callOverride = true; // you pressed play during a call: leave it alone
        }
    };

    private final Runnable callPoll = new Runnable() {
        @Override
        public void run() {
            if (!noInt || player == null) return;
            try {
                final int m = ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).getMode();
                final boolean call = m == android.media.AudioManager.MODE_RINGTONE
                        || m == android.media.AudioManager.MODE_IN_CALL
                        || m == android.media.AudioManager.MODE_IN_COMMUNICATION;
                inCall = call;
                if (call) {
                    if (!callOverride && player.getPlayWhenReady() && !pausedByCall) {
                        player.pause();
                        pausedByCall = true;
                    }
                } else {
                    callOverride = false;
                    if (pausedByCall) {
                        pausedByCall = false;
                        if (pausedForDevice == null) player.play();
                    }
                }
            } catch (Throwable ignored) {
                // keep polling
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** A key for headphones that belong to a person ("bt:Name", "wired", "usb:Name"), else null. */
    @Nullable
    private static String headKey(android.media.AudioDeviceInfo d) {
        if (d == null || !d.isSink()) return null;
        switch (d.getType()) {
            case android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case android.media.AudioDeviceInfo.TYPE_BLE_HEADSET:
                return "bt:" + d.getProductName();
            case android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET:
                return "wired";
            case android.media.AudioDeviceInfo.TYPE_USB_HEADSET:
                return "usb:" + d.getProductName();
            default:
                return null;
        }
    }

    private void applyInterruptions() {
        if (player == null || mediaAttrs == null) return;
        final boolean on = Prefs.getBool(this, Prefs.NO_INTERRUPT, false);
        if (noIntInit && on == noInt) return;
        noIntInit = true;
        noInt = on;
        player.setAudioAttributes(mediaAttrs, !on);
        player.setHandleAudioBecomingNoisy(!on);
        handler.removeCallbacks(callPoll);
        final android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (noIntDevices != null) {
            try { am.unregisterAudioDeviceCallback(noIntDevices); } catch (Throwable ignored) { }
            noIntDevices = null;
        }
        pausedByCall = false;
        inCall = false;
        callOverride = false;
        pausedForDevice = null;
        if (!on) return;
        noIntDevices = new android.media.AudioDeviceCallback() {
            @Override
            public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] removed) {
                if (player == null || removed == null) return;
                for (android.media.AudioDeviceInfo d : removed) {
                    final String k = headKey(d);
                    if (k == null) continue;
                    if (player.getPlayWhenReady()) {
                        player.pause();
                        pausedForDevice = k;
                        pausedForDeviceAt = android.os.SystemClock.elapsedRealtime();
                    }
                    break;
                }
            }

            @Override
            public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] added) {
                if (player == null || added == null || pausedForDevice == null) return;
                if (android.os.SystemClock.elapsedRealtime() - pausedForDeviceAt > REJOIN_MS) {
                    pausedForDevice = null;
                    return;
                }
                for (android.media.AudioDeviceInfo d : added) {
                    final String k = headKey(d);
                    if (k == null || !k.equals(pausedForDevice)) continue;
                    // give the route a moment to settle before the sound starts
                    handler.postDelayed(() -> {
                        if (player != null && k.equals(pausedForDevice) && !pausedByCall
                                && !player.getPlayWhenReady()) {
                            pausedForDevice = null;
                            player.play();
                        }
                    }, 700);
                    break;
                }
            }
        };
        try {
            am.registerAudioDeviceCallback(noIntDevices, handler);
        } catch (Throwable t) {
            noIntDevices = null;
        }
        handler.post(callPoll);
    }

    /** Applies the "no interruptions" setting to the running player (Settings calls this). */
    public static void refreshInterruptions() {
        final PlaybackService s = instance;
        if (s == null || s.player == null) return;
        s.handler.post(s::applyInterruptions);
    }

    // ----- Smooth speed -----
    // The speed follows its target like a spring: it leaves fast, swings a little past and settles.
    // It works on the ratio (the log of the speed), which is what the ear follows. A new target while
    // it is moving (dragging the slider, or the slider's release call) just changes where it is heading,
    // so nothing restarts or jumps.
    private double spX, spV, spTarget;
    private boolean spRunning, spPitchFollows;
    private long spLast;
    private final Runnable rampStep = new Runnable() {
        @Override
        public void run() {
            if (player == null) {
                spRunning = false;
                return;
            }
            final long now = android.os.SystemClock.uptimeMillis();
            final double dt = Math.min(0.05, Math.max(0.001, (now - spLast) / 1000.0));
            spLast = now;
            final double zeta = 0.62, w0 = 9.0;
            final double acc = w0 * w0 * (spTarget - spX) - 2 * zeta * w0 * spV;
            spV += acc * dt;
            spX += spV * dt;
            final boolean settled = Math.abs(spTarget - spX) < 0.0015 && Math.abs(spV) < 0.01;
            final float sp = settled ? (float) Math.exp(spTarget) : Math.max(0.1f, (float) Math.exp(spX));
            player.setPlaybackParameters(new PlaybackParameters(sp, spPitchFollows ? sp : 1f));
            if (settled) spRunning = false;
            else handler.postDelayed(this, 30);
        }
    };

    /** Speed changes spring to the new value instead of jumping. A paused player applies at once. */
    private void setParamsSmooth(PlaybackParameters target) {
        if (player == null) return;
        final PlaybackParameters cur = player.getPlaybackParameters();
        spPitchFollows = !Prefs.getBool(this, Prefs.KEEP_PITCH, true);
        if (!Prefs.getBool(this, Prefs.SMOOTH_SPEED, true) || (!spRunning && !player.isPlaying())
                || (!spRunning && Math.abs(cur.speed - target.speed) < 0.01f)) {
            handler.removeCallbacks(rampStep);
            spRunning = false;
            player.setPlaybackParameters(target);
            return;
        }
        spTarget = Math.log(Math.max(0.1f, target.speed));
        if (!spRunning) {
            spX = Math.log(Math.max(0.1f, cur.speed));
            spV = 0;
            spLast = android.os.SystemClock.uptimeMillis();
            spRunning = true;
            handler.post(rampStep);
        }
    }

    /** One of: play, next, prev, fav, shuffle, repeat, fwd, back (anything else does nothing). */
    private void runAction(String what) {
        final PlaybackService s = this;
        final Player p = mediaSession != null ? mediaSession.getPlayer() : player;
        switch (what) {
            case "play":
                if (p.isPlaying() || p.getPlayWhenReady()) p.pause(); else p.play();
                break;
            case "next": p.seekToNext(); break;
            case "prev": p.seekToPrevious(); break;
            case "shuffle": p.setShuffleModeEnabled(!p.getShuffleModeEnabled()); break;
            case "repeat":
                p.setRepeatMode(p.getRepeatMode() == Player.REPEAT_MODE_OFF ? Player.REPEAT_MODE_ALL
                        : p.getRepeatMode() == Player.REPEAT_MODE_ALL ? Player.REPEAT_MODE_ONE
                        : Player.REPEAT_MODE_OFF);
                break;
            case "fav": s.toggleHeart(); break;
            case "fwd": p.seekTo(Math.min(p.getDuration() == C.TIME_UNSET ? Long.MAX_VALUE : p.getDuration(),
                    p.getCurrentPosition() + 15_000)); break;
            case "back": p.seekTo(Math.max(0, p.getCurrentPosition() - 15_000)); break;
            default: break;
        }
        s.pushWidget();
    }

    // ---- headset button: one press plays/pauses, the other presses do what Settings says ----

    private int hsClicks;
    private boolean hsLong;
    private final Runnable hsRun = () -> {
        final int n = hsClicks;
        hsClicks = 0;
        if (n <= 0) return;
        runAction(n == 1 ? "play"
                : Prefs.getString(this, n == 2 ? Prefs.HS_DOUBLE : Prefs.HS_TRIPLE, n == 2 ? "next" : "prev"));
    };

    private boolean headsetButton(android.view.KeyEvent e) {
        final int code = e.getKeyCode();
        if (code != android.view.KeyEvent.KEYCODE_HEADSETHOOK
                && code != android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
        if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return true;
        if (e.getRepeatCount() == 0) {
            hsLong = false;
            hsClicks++;
            handler.removeCallbacks(hsRun);
            if (hsClicks >= 3) hsRun.run(); else handler.postDelayed(hsRun, 300);
        } else if (!hsLong) {
            // held down: this was not a click
            hsLong = true;
            hsClicks = 0;
            handler.removeCallbacks(hsRun);
            runAction(Prefs.getString(this, Prefs.HS_LONG, "none"));
        }
        return true;
    }

    private void pushWidget() {
        handler.removeCallbacks(widgetPush);
        handler.postDelayed(widgetPush, 200);
    }

    private final ResolvingDataSource.Resolver ytResolver = new ResolvingDataSource.Resolver() {
        @Override
        public DataSpec resolveDataSpec(DataSpec dataSpec) throws IOException {
            if (!YtTrack.SCHEME.equals(dataSpec.uri.getScheme())) return dataSpec;
            String id = dataSpec.uri.getSchemeSpecificPart();
            // a copy on the phone beats streaming
            android.net.Uri offline = com.hamo.styrixplayer.yt.YtLocal.localUri(id);
            if (offline != null) return dataSpec.withUri(offline);
            try {
                return dataSpec.withUri(android.net.Uri.parse(YtStreams.urlFor(id)));
            } catch (IOException e) {
                YtStreams.forget(id);
                throw e;
            }
        }
    };

    private final MediaLibraryService.MediaLibrarySession.Callback callback =
            new MediaLibraryService.MediaLibrarySession.Callback() {
        @Override
        public MediaSession.ConnectionResult onConnect(MediaSession session,
                                                       MediaSession.ControllerInfo controller) {
            if (isCarController(controller)) {
                carControllers.add(controller);
                handler.post(PlaybackService.this::loadCarLyrics);
            }
            SessionCommands commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                    .buildUpon()
                    .add(SLEEP_COMMAND)
                    .add(FAV_COMMAND)
                    .add(DL_COMMAND)
                    .build();
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(commands)
                    .setCustomLayout(layout)
                    .build();
        }

        // ---- browsing (Android Auto and other media browsers) ----

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                MediaLibraryService.MediaLibrarySession session, MediaSession.ControllerInfo browser,
                @Nullable MediaLibraryService.LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(AutoBrowser.root(), params));
        }

        @Override
        public ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> onGetChildren(
                MediaLibraryService.MediaLibrarySession session, MediaSession.ControllerInfo browser,
                String parentId, int page, int pageSize, @Nullable MediaLibraryService.LibraryParams params) {
            return Futures.submit(() -> {
                final java.util.List<MediaItem> all = AutoBrowser.children(PlaybackService.this, parentId);
                if (parentId.equals("fav") || parentId.equals("all") || parentId.startsWith("pl:")
                        || parentId.startsWith("album:") || parentId.startsWith("artist:")) {
                    lastBrowseCtx = parentId;
                }
                final int from = Math.min(all.size(), Math.max(0, page) * Math.max(1, pageSize));
                final int to = Math.min(all.size(), from + Math.max(1, pageSize));
                return LibraryResult.ofItemList(
                        com.google.common.collect.ImmutableList.copyOf(all.subList(from, to)), params);
            }, browseExec);
        }

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
                MediaLibraryService.MediaLibrarySession session, MediaSession.ControllerInfo browser,
                String mediaId) {
            return Futures.submit(() -> {
                final MediaItem it = AutoBrowser.item(PlaybackService.this, mediaId);
                return it == null ? LibraryResult.<MediaItem>ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                        : LibraryResult.ofItem(it, null);
            }, browseExec);
        }

        @Override
        public ListenableFuture<LibraryResult<Void>> onSearch(
                MediaLibraryService.MediaLibrarySession session, MediaSession.ControllerInfo browser,
                String query, @Nullable MediaLibraryService.LibraryParams params) {
            return Futures.submit(() -> {
                final int n = AutoBrowser.search(PlaybackService.this, query).size();
                session.notifySearchResultChanged(browser, query, n, params);
                return LibraryResult.ofVoid();
            }, browseExec);
        }

        @Override
        public ListenableFuture<LibraryResult<com.google.common.collect.ImmutableList<MediaItem>>> onGetSearchResult(
                MediaLibraryService.MediaLibrarySession session, MediaSession.ControllerInfo browser,
                String query, int page, int pageSize, @Nullable MediaLibraryService.LibraryParams params) {
            return Futures.submit(() -> {
                final java.util.List<MediaItem> out = new java.util.ArrayList<>();
                for (com.hamo.styrixplayer.data.Song s : AutoBrowser.search(PlaybackService.this, query)) {
                    out.add(AutoBrowser.playable(PlaybackService.this, s));
                }
                final int from = Math.min(out.size(), Math.max(0, page) * Math.max(1, pageSize));
                final int to = Math.min(out.size(), from + Math.max(1, pageSize));
                return LibraryResult.ofItemList(
                        com.google.common.collect.ImmutableList.copyOf(out.subList(from, to)), params);
            }, browseExec);
        }

        /**
         * A browser sends bare ids (no file uri): fill in the real songs. One tapped song from a browse
         * list becomes the whole list starting at that song (the part before it follows at the end);
         * a voice request ("play ...") becomes the matching songs. Items with a uri pass through.
         */
        @Override
        public ListenableFuture<java.util.List<MediaItem>> onAddMediaItems(
                MediaSession session, MediaSession.ControllerInfo controller, java.util.List<MediaItem> items) {
            return Futures.submit(() -> {
                if (items.size() == 1 && items.get(0).localConfiguration == null) {
                    final MediaItem tapped = items.get(0);
                    final CharSequence query = tapped.requestMetadata.searchQuery;
                    final java.util.List<MediaItem> q = new java.util.ArrayList<>();
                    if (query != null && query.length() > 0) {
                        for (com.hamo.styrixplayer.data.Song s : AutoBrowser.search(PlaybackService.this,
                                query.toString())) {
                            q.add(AutoBrowser.playable(PlaybackService.this, s));
                        }
                        if (q.isEmpty()) {
                            for (com.hamo.styrixplayer.data.Song s : AutoBrowser.songsOf(PlaybackService.this, "all")) {
                                q.add(AutoBrowser.playable(PlaybackService.this, s));
                            }
                        }
                        return q;
                    }
                    final AutoBrowser.Queue bq = AutoBrowser.queueFor(PlaybackService.this, tapped, lastBrowseCtx);
                    q.addAll(bq.items.subList(bq.index, bq.items.size()));
                    q.addAll(bq.items.subList(0, bq.index));
                    return q;
                }
                return AutoBrowser.resolve(PlaybackService.this, items);
            }, browseExec);
        }

        @Override
        public boolean onMediaButtonEvent(MediaSession session, MediaSession.ControllerInfo controller,
                                          Intent intent) {
            final android.view.KeyEvent ke = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            return ke != null && headsetButton(ke);
        }

        @Override
        public void onDisconnected(MediaSession session, MediaSession.ControllerInfo controller) {
            if (carControllers.remove(controller) && carControllers.isEmpty()) {
                handler.post(() -> setCarLine(""));
            }
        }

        @Override
        public ListenableFuture<SessionResult> onCustomCommand(MediaSession session,
                                                               MediaSession.ControllerInfo controller,
                                                               SessionCommand customCommand,
                                                               Bundle args) {
            if (ACTION_SLEEP_TIMER.equals(customCommand.customAction)) {
                long minutes = args.getLong(EXTRA_MINUTES, 0);
                handler.removeCallbacks(sleepRunnable);
                if (minutes > 0) handler.postDelayed(sleepRunnable, minutes * 60_000L);
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (ACTION_FAV.equals(customCommand.customAction)) {
                toggleHeart();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (ACTION_DL.equals(customCommand.customAction)) {
                downloadCurrent();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED));
        }
    };

    @Nullable
    private String currentYtId() {
        MediaItem it = player == null ? null : player.getCurrentMediaItem();
        return it != null && YtTrack.isYtId(it.mediaId)
                ? it.mediaId.substring(YtTrack.ID_PREFIX.length()) : null;
    }

    private long currentLocalId() {
        MediaItem it = player == null ? null : player.getCurrentMediaItem();
        if (it == null || YtTrack.isYtId(it.mediaId)) return -1;
        try {
            return Long.parseLong(it.mediaId);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The heart: likes the song on YouTube Music, or adds a phone song to Favorites. */
    private void toggleHeart() {
        final String yt = currentYtId();
        if (yt != null) {
            if (!com.hamo.styrixplayer.yt.YtAuth.isSignedIn(this)) {
                android.widget.Toast.makeText(this, I18n.t("Sign in to YouTube (Settings) to like songs"),
                        android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            final boolean liked = !com.hamo.styrixplayer.yt.YtLikes.isLiked(this, yt);
            com.hamo.styrixplayer.yt.YtLikes.set(this, yt, liked);
            updateLayout();
            final android.content.Context app = getApplicationContext();
            new Thread(() -> {
                try {
                    com.hamo.styrixplayer.yt.YtMusicApi.setLiked(app, yt, liked);
                } catch (Exception e) {
                    com.hamo.styrixplayer.yt.YtLikes.set(app, yt, !liked);
                    handler.post(this::updateLayout);
                }
            }, "notif-like").start();
            return;
        }
        long id = currentLocalId();
        if (id < 0) return;
        Db.get(this).toggleFavorite(id);
        updateLayout();
    }

    /** The download button: saves the streamed song to the phone. */
    private void downloadCurrent() {
        String yt = currentYtId();
        MediaItem cur = player == null ? null : player.getCurrentMediaItem();
        if (yt == null || cur == null) return;
        androidx.media3.common.MediaMetadata m = cur.mediaMetadata;
        com.hamo.styrixplayer.yt.YtDownloads.Task running = com.hamo.styrixplayer.yt.YtDownloads.get(yt);
        if (running != null) {
            com.hamo.styrixplayer.yt.YtDownloads.cancel(yt);
            android.widget.Toast.makeText(this, I18n.t("Cancelling download…"),
                    android.widget.Toast.LENGTH_SHORT).show();
            scheduleLayout();
            return;
        }
        com.hamo.styrixplayer.yt.YtDownloads.start(this, yt,
                m.title == null ? "" : m.title.toString(),
                m.artist == null ? "" : m.artist.toString(),
                m.artworkUri == null ? "" : m.artworkUri.toString());
        android.widget.Toast.makeText(this, I18n.t("Download started"),
                android.widget.Toast.LENGTH_SHORT).show();
        scheduleLayout();
    }

    // download progress arrives on a worker thread; the session must be touched on the main one
    private final Runnable layoutTask = this::updateLayout;

    /** One refresh a moment later, however many requests come in (song changes, download progress). */
    private void scheduleLayout() {
        handler.removeCallbacks(layoutTask);
        handler.postDelayed(layoutTask, 500);
    }

    private final Runnable layoutRefresh = this::scheduleLayout;

    /** Builds the heart + download buttons for the playing song and hands them to the notification. */
    private void updateLayout() {
        if (mediaSession == null || player == null) return;
        pushWidget();
        String yt = currentYtId();
        long local = currentLocalId();
        boolean liked = false, canDownload = false, hasHeart = false, downloading = false;
        if (yt != null) {
            hasHeart = true;
            liked = com.hamo.styrixplayer.yt.YtLikes.isLiked(this, yt);
            canDownload = com.hamo.styrixplayer.yt.YtLocal.songIdFor(this, yt) <= 0;
            downloading = canDownload && com.hamo.styrixplayer.yt.YtDownloads.get(yt) != null;
        } else if (local >= 0) {
            hasHeart = true;
            liked = Db.get(this).isFavorite(local);
        }
        String key = hasHeart + "/" + liked + "/" + canDownload + "/" + downloading;
        if (key.equals(layoutKey)) return;
        layoutKey = key;
        com.google.common.collect.ImmutableList.Builder<androidx.media3.session.CommandButton> b =
                com.google.common.collect.ImmutableList.builder();
        if (hasHeart) {
            b.add(new androidx.media3.session.CommandButton.Builder()
                    .setDisplayName(I18n.t(liked ? "Remove from favorites" : "Add to favorites"))
                    .setIconResId(liked ? R.drawable.ic_favorite : R.drawable.ic_favorite_border)
                    .setSessionCommand(FAV_COMMAND)
                    .build());
        }
        if (canDownload) {
            b.add(new androidx.media3.session.CommandButton.Builder()
                    .setDisplayName(I18n.t(downloading ? "Cancel download" : "Download"))
                    .setIconResId(downloading ? R.drawable.ic_close : R.drawable.ic_download)
                    .setSessionCommand(DL_COMMAND)
                    .build());
        }
        layout = b.build();
        mediaSession.setCustomLayout(layout);
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        // the little badge on the cover in the notification: our own icon, not media3's default
        androidx.media3.session.DefaultMediaNotificationProvider provider =
                new androidx.media3.session.DefaultMediaNotificationProvider(this);
        provider.setSmallIcon(R.drawable.ic_stat_note);
        setMediaNotificationProvider(provider);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();

        // Songs from YouTube Music have a "ytm:<videoId>" address. It is turned into a real stream
        // URL right before loading, so queued songs never hold an expired link.
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(NpDownloader.UA)
                .setAllowCrossProtocolRedirects(true);
        final DataSource.Factory plain = new ResolvingDataSource.Factory(
                new DefaultDataSource.Factory(this, http), ytResolver);
        // Streamed songs also go through a disk cache keyed by "ytm:<videoId>" (see MusicCache).
        // Local files and songs already downloaded to the phone skip it, so nothing is stored twice.
        final androidx.media3.datasource.cache.SimpleCache musicCache = MusicCache.get(this);
        final DataSource.Factory cachedFactory = musicCache == null ? plain
                : new androidx.media3.datasource.cache.CacheDataSource.Factory()
                        .setCache(musicCache)
                        .setUpstreamDataSourceFactory(plain)
                        .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
        DataSource.Factory upstream = () -> new RoutingDataSource(
                plain.createDataSource(), cachedFactory.createDataSource(), spec -> {
                    if (musicCache == null || !MusicCache.enabled(PlaybackService.this)) return false;
                    if (!YtTrack.SCHEME.equals(spec.uri.getScheme())) return false;
                    return com.hamo.styrixplayer.yt.YtLocal.localUri(spec.uri.getSchemeSpecificPart()) == null;
                });

        ReverbProcessor.Settings.load(this);
        // Same audio output as the default one, plus the reverb and a listener that feeds the visualizer.
        AudioRenderers renderers = makeRenderers(true);
        player = new ExoPlayer.Builder(this, renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(upstream))
                .setAudioAttributes(attrs, /* handleAudioFocus= */ true)
                .setHandleAudioBecomingNoisy(true) // pause on headphone unplug
                // keeps CPU and Wi-Fi awake while streaming with the screen off
                .setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
                .build();
        player.addListener(playerListener);
        EqEngine.attach(this, player.getAudioSessionId());
        player.setSkipSilenceEnabled(Prefs.getBool(this, Prefs.SKIP_SILENCE, false));
        mediaAttrs = attrs;
        player.addListener(noIntListener);
        applyInterruptions();
        statsTracker = new StatsTracker(this, player);
        player.addListener(statsTracker);
        ParamEq.load(this);
        ParamEq.watchOutputs(this);
        Normalizer.bindMain(this, player, renderers.lastGain);
        crossfader = new Crossfader(this, player, upstream, attrs, makeRenderers(false));

        // Tapping the notification opens the full-screen player
        PendingIntent openPlayer = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        // Skips and song changes from the app, notification and headset go through this wrapper so
        // the crossfade can keep the old song sounding until it has taken over.
        final androidx.media3.common.ForwardingPlayer sessionPlayer =
                new androidx.media3.common.ForwardingPlayer(player) {
                    @Override public androidx.media3.common.MediaMetadata getMediaMetadata() {
                        final androidx.media3.common.MediaMetadata m = super.getMediaMetadata();
                        if (carControllers.isEmpty()) return m;
                        final androidx.media3.common.MediaMetadata.Builder b = m.buildUpon();
                        final MediaItem cur = super.getCurrentMediaItem();
                        if (cur != null && !YtTrack.isYtId(cur.mediaId)) {
                            try {
                                b.setArtworkUri(ArtProvider.uri(PlaybackService.this, Long.parseLong(cur.mediaId)));
                            } catch (NumberFormatException ignored) {
                                // not a phone song
                            }
                        }
                        final String l = carLine;
                        if (!l.isEmpty()) {
                            final StringBuilder sub = new StringBuilder();
                            if (m.title != null) sub.append(m.title);
                            if (m.artist != null) sub.append(sub.length() > 0 ? " \u00B7 " : "").append(m.artist);
                            b.setTitle(l).setArtist(sub.toString());
                        }
                        return b.build();
                    }
                    @Override public void setPlaybackParameters(PlaybackParameters p) {
                        setParamsSmooth(p);
                    }
                    @Override public void setPlaybackSpeed(float speed) {
                        final boolean keep = Prefs.getBool(PlaybackService.this, Prefs.KEEP_PITCH, true);
                        setParamsSmooth(new PlaybackParameters(speed, keep ? 1f : speed));
                    }
                    @Override public void addListener(Player.Listener l) {
                        sessionListeners.add(l);
                        super.addListener(l);
                    }
                    @Override public void removeListener(Player.Listener l) {
                        sessionListeners.remove(l);
                        super.removeListener(l);
                    }

                    private boolean fade(Runnable r) {
                        return crossfader != null && crossfader.beforeSkip(r);
                    }

                    @Override public void seekToNext() {
                        if (!hasNextMediaItem() || !fade(() -> PlaybackService.this.player.seekToNext())) PlaybackService.this.player.seekToNext();
                    }
                    @Override public void seekToNextMediaItem() {
                        if (!hasNextMediaItem() || !fade(() -> PlaybackService.this.player.seekToNextMediaItem())) PlaybackService.this.player.seekToNextMediaItem();
                    }
                    @Override public void seekToPrevious() {
                        if (PlaybackService.this.player.getCurrentPosition() > PlaybackService.this.player.getMaxSeekToPreviousPosition()
                                || !fade(() -> PlaybackService.this.player.seekToPrevious())) PlaybackService.this.player.seekToPrevious();
                    }
                    @Override public void seekToPreviousMediaItem() {
                        if (!fade(() -> PlaybackService.this.player.seekToPreviousMediaItem())) PlaybackService.this.player.seekToPreviousMediaItem();
                    }
                    @Override public void seekTo(int index, long positionMs) {
                        if (index == PlaybackService.this.player.getCurrentMediaItemIndex()
                                || !fade(() -> PlaybackService.this.player.seekTo(index, positionMs))) PlaybackService.this.player.seekTo(index, positionMs);
                    }
                };
        sessionPlayerRef = sessionPlayer;
        mediaSession = new MediaLibraryService.MediaLibrarySession.Builder(this, sessionPlayer, callback)
                .setSessionActivity(openPlayer)
                .build();
        com.hamo.styrixplayer.yt.YtDownloads.addListener(layoutRefresh);
        scheduleLayout();
    }

    /**
     * Stay a foreground service while paused. Without this, media3 drops to a plain background
     * service the moment playback pauses, and aggressive battery managers (HyperOS and friends)
     * kill it a minute later, taking the notification with it.
     */
    /** Audio output: normalization gain, reverb, and the visualizer feed on the main player only. */
    private AudioRenderers makeRenderers(final boolean viz) {
        return new AudioRenderers(this, viz);
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    @Override
    public void onUpdateNotification(MediaSession session, boolean startInForegroundRequired) {
        super.onUpdateNotification(session, true);
    }

    @Nullable
    @Override
    public MediaLibraryService.MediaLibrarySession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    private void saveResume() {
        if (player == null) return;
        if (!Prefs.getBool(this, Prefs.RESUME, true)) return;
        ResumeStore.save(this, player);
    }

    private void applyTrackSpeed(@Nullable MediaItem item) {
        if (item == null || player == null) return;
        if (!Prefs.getBool(this, Prefs.SPEED_PER_TRACK, false)) return;
        // A song with no saved speed (or a streamed one) keeps whatever is playing now, so the
        // pitch doesn't jump back to normal at every track change.
        PlaybackParameters now = player.getPlaybackParameters();
        float speed = now.speed;
        try {
            speed = Db.get(this).getSpeed(Long.parseLong(item.mediaId), now.speed);
        } catch (NumberFormatException ignored) {
        }
        boolean keepPitch = Prefs.getBool(this, Prefs.KEEP_PITCH, true);
        float pitch = keepPitch ? 1f : speed;
        if (speed == now.speed && pitch == now.pitch) return;
        setParamsSmooth(new PlaybackParameters(speed, pitch));
    }

    @Override
    public void onDestroy() {
        instance = null;
        handler.removeCallbacks(widgetTick);
        PlayerWidget.serviceStopped(this);
        if (statsTracker != null) statsTracker.release();
        ParamEq.unwatchOutputs(this);
        if (noIntDevices != null) {
            try {
                ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).unregisterAudioDeviceCallback(noIntDevices);
            } catch (Throwable ignored) {
                // already gone
            }
            noIntDevices = null;
        }
        EqEngine.release();
        com.hamo.styrixplayer.yt.YtDownloads.removeListener(layoutRefresh);
        handler.removeCallbacksAndMessages(null);
        if (crossfader != null) { crossfader.release(); crossfader = null; }
        Normalizer.release();
        browseExec.shutdown();
        lyricsExec.shutdown();
        if (player != null) {
            if (player.getMediaItemCount() > 0) saveResume();
            player.removeListener(playerListener);
        }
        if (mediaSession != null) {
            mediaSession.getPlayer().release();
            mediaSession.release();
            mediaSession = null;
        }
        player = null;
        super.onDestroy();
    }
}
