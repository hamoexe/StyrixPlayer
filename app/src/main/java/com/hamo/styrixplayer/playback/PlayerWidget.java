package com.hamo.styrixplayer.playback;

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.RemoteViews;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.ui.ArtLoader;
import com.hamo.styrixplayer.ui.MainActivity;
import com.hamo.styrixplayer.ui.QueueActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home-screen widget: cover, title, artist, previous / play-pause / next. It is drawn from a small
 * saved state (title, artist, playing, cover, color), so it also shows the last song when the app is
 * not running. The player service calls {@link #push} whenever the song or play state changes.
 * Buttons go to this receiver as broadcasts, which hand them to the running player service
 * ({@link PlaybackService#widgetAction}); when the service is not running they open the app.
 */
public class PlayerWidget extends AppWidgetProvider {

    private static final String PREFS = "widget";
    private static final String ART_FILE = "widget_art.png";
    private static final int ART_PX = 240;
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static String lastArtId = "";

    static final String ACTION = "com.hamo.styrixplayer.WIDGET_ACTION";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION.equals(intent.getAction())) {
            PlaybackService.widgetAction(intent.getStringExtra("a"));
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        render(context, false);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id,
                                          android.os.Bundle newOptions) {
        render(context, false);
    }

    private static boolean hasWidgets(Context c) {
        final AppWidgetManager m = AppWidgetManager.getInstance(c);
        return m.getAppWidgetIds(new ComponentName(c, PlayerWidget.class)).length > 0;
    }

    /** Called by the player service (main thread) when the song or the play state changed. */
    public static void push(final Context ctx, @Nullable final Player player, final boolean fav) {
        final Context app = ctx.getApplicationContext();
        if (player == null || !hasWidgets(app)) return;
        final MediaItem item = player.getCurrentMediaItem();
        final boolean playing = player.isPlaying()
                || (player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_BUFFERING);
        final String id = item == null ? "" : item.mediaId;
        final String title = item == null || item.mediaMetadata.title == null ? "" : item.mediaMetadata.title.toString();
        final String artist = item == null || item.mediaMetadata.artist == null ? "" : item.mediaMetadata.artist.toString();
        final boolean shuffle = player.getShuffleModeEnabled();
        final int repeat = player.getRepeatMode();
        long dur = player.getDuration();
        if (dur <= 0) dur = 0;
        final long durMs = dur;
        final long posMs = Math.max(0, player.getCurrentPosition());
        final Uri songUri = item != null && item.localConfiguration != null ? item.localConfiguration.uri : null;
        final Uri artUri = item == null ? null : item.mediaMetadata.artworkUri;
        EXEC.execute(() -> {
            final SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            final SharedPreferences.Editor ed = sp.edit()
                    .putString("title", title).putString("artist", artist)
                    .putBoolean("playing", playing).putBoolean("shuffle", shuffle)
                    .putInt("repeat", repeat).putBoolean("fav", fav)
                    .putLong("dur", durMs).putLong("pos", posMs)
                    .putLong("posAt", SystemClock.elapsedRealtime());
            if (!id.equals(lastArtId) && !id.isEmpty()) {
                lastArtId = id;
                Bitmap art = null;
                try {
                    art = ArtLoader.decode(app, songUri, artUri, ART_PX);
                } catch (Throwable ignored) {
                    // no cover: the icon is shown
                }
                if (art != null) {
                    ed.putInt("color", tintFrom(art)).putBoolean("hasArt", true);
                    save(app, rounded(art));
                } else {
                    ed.putInt("color", 0).putBoolean("hasArt", false);
                }
            }
            ed.apply();
            render(app, false);
        });
    }

    /** Moves the progress bar and the elapsed time (called every second while playing). */
    public static void tick(final Context ctx, @Nullable final Player player) {
        final Context app = ctx.getApplicationContext();
        if (player == null || !player.isPlaying() || !hasWidgets(app)) return;
        final PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) return;
        long dur = player.getDuration();
        if (dur <= 0) dur = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("dur", 0);
        final long pos = Math.max(0, player.getCurrentPosition());
        final RemoteViews v = new RemoteViews(app.getPackageName(), R.layout.widget_player);
        progress(v, app, pos, dur, true);
        final AppWidgetManager m = AppWidgetManager.getInstance(app);
        try {
            m.partiallyUpdateAppWidget(m.getAppWidgetIds(new ComponentName(app, PlayerWidget.class)), v);
        } catch (Throwable ignored) {
            // the next full update fixes it
        }
    }

    /** The service has stopped: keep the last song on show, but make the buttons open the app. */
    public static void serviceStopped(Context ctx) {
        final Context app = ctx.getApplicationContext();
        if (!hasWidgets(app)) return;
        EXEC.execute(() -> {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("playing", false).apply();
            render(app, true);
        });
    }

    private static boolean serviceRunning(Context c) {
        try {
            final ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            for (ActivityManager.RunningServiceInfo s : am.getRunningServices(Integer.MAX_VALUE)) {
                if (PlaybackService.class.getName().equals(s.service.getClassName())) return true;
            }
        } catch (Throwable ignored) {
            // unknown: treat as stopped, the buttons then open the app
        }
        return false;
    }

    /** stopped: the player service is going away, so the buttons open the app. */
    private static void render(Context c, boolean stopped) {
        final AppWidgetManager m = AppWidgetManager.getInstance(c);
        final int[] ids = m.getAppWidgetIds(new ComponentName(c, PlayerWidget.class));
        if (ids.length == 0) return;
        final SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String title = sp.getString("title", "");
        final String artist = sp.getString("artist", "");
        final boolean playing = sp.getBoolean("playing", false);
        final boolean live = !stopped && serviceRunning(c) && !title.isEmpty();

        final boolean shuffle = sp.getBoolean("shuffle", false);
        final int repeat = sp.getInt("repeat", Player.REPEAT_MODE_OFF);
        final boolean fav = sp.getBoolean("fav", false);
        final long dur = sp.getLong("dur", 0);
        long pos = sp.getLong("pos", 0);
        if (playing) pos += SystemClock.elapsedRealtime() - sp.getLong("posAt", SystemClock.elapsedRealtime());
        if (dur > 0) pos = Math.min(pos, dur);

        final int tint = sp.getInt("color", 0);
        final int base = tint != 0 ? tint : Color.parseColor("#FF1D1B24");
        final float[] hsv = new float[3];
        Color.colorToHSV(base, hsv);
        hsv[1] = Math.min(hsv[1], 0.35f);
        hsv[2] = 0.95f;
        final int accent = Color.HSVToColor(hsv);
        final int off = Color.parseColor("#99FFFFFF");

        final RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_player);
        v.setTextViewText(R.id.w_title, title.isEmpty() ? I18n.t("Nothing playing") : title);
        v.setTextViewText(R.id.w_artist, artist);
        v.setImageViewResource(R.id.w_play, playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play);
        v.setInt(R.id.w_play, "setColorFilter", base);
        v.setInt(R.id.w_play_bg, "setColorFilter", accent);

        v.setImageViewResource(R.id.w_fav, fav ? R.drawable.ic_w_heart_filled : R.drawable.ic_w_heart_outline);
        v.setInt(R.id.w_fav, "setColorFilter", fav ? accent : Color.WHITE);
        v.setInt(R.id.w_shuffle, "setColorFilter", shuffle ? accent : off);
        v.setImageViewResource(R.id.w_repeat,
                repeat == Player.REPEAT_MODE_ONE ? R.drawable.ic_w_repeat_one : R.drawable.ic_w_repeat);
        v.setInt(R.id.w_repeat, "setColorFilter", repeat != Player.REPEAT_MODE_OFF ? accent : off);
        v.setInt(R.id.w_lyrics, "setColorFilter", Color.WHITE);
        v.setInt(R.id.w_queue, "setColorFilter", Color.WHITE);
        v.setInt(R.id.w_bg, "setImageAlpha", 235);

        progress(v, c, pos, dur, playing);
        v.setTextViewText(R.id.w_duration, fmt(dur));

        Bitmap art = null;
        if (sp.getBoolean("hasArt", false)) {
            art = BitmapFactory.decodeFile(new File(c.getCacheDir(), ART_FILE).getPath());
        }
        if (art != null) v.setImageViewBitmap(R.id.w_art, art);
        else v.setImageViewResource(R.id.w_art, R.mipmap.ic_launcher);
        v.setInt(R.id.w_bg, "setColorFilter", base);

        final PendingIntent open = openPlayer(c);
        v.setOnClickPendingIntent(R.id.w_art, open);
        v.setOnClickPendingIntent(R.id.w_text_area, open);
        v.setOnClickPendingIntent(R.id.w_prev, live ? action(c, "prev") : open);
        v.setOnClickPendingIntent(R.id.w_play, live ? action(c, "play") : open);
        v.setOnClickPendingIntent(R.id.w_next, live ? action(c, "next") : open);
        v.setOnClickPendingIntent(R.id.w_shuffle, live ? action(c, "shuffle") : open);
        v.setOnClickPendingIntent(R.id.w_repeat, live ? action(c, "repeat") : open);
        v.setOnClickPendingIntent(R.id.w_fav, live ? action(c, "fav") : open);
        v.setOnClickPendingIntent(R.id.w_lyrics, openLyrics(c));
        v.setOnClickPendingIntent(R.id.w_queue, PendingIntent.getActivity(c, 21,
                new Intent(c, QueueActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        m.updateAppWidget(ids, v);
    }

    /** Elapsed time and the wavy progress line (a small bitmap: the played part waves, the rest is flat). */
    private static void progress(RemoteViews v, Context c, long pos, long dur, boolean playing) {
        final int tint = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("color", 0);
        v.setTextViewText(R.id.w_elapsed, fmt(pos));
        v.setImageViewBitmap(R.id.w_progress_img, wave(dur > 0 ? Math.min(1f, pos / (float) dur) : 0f, playing));
    }

    private static Bitmap wave(float frac, boolean playing) {
        final int w = 560, h = 36;
        final float mid = h / 2f, stroke = 6f, amp = playing ? 6f : 3f, len = 40f;
        final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Canvas cv = new Canvas(b);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(stroke);
        final float x0 = stroke, x1 = w - stroke, xp = x0 + (x1 - x0) * frac;
        p.setColor(0x55FFFFFF);
        cv.drawLine(xp, mid, x1, mid, p);
        p.setColor(Color.WHITE);
        final android.graphics.Path path = new android.graphics.Path();
        final float phase = playing ? (SystemClock.elapsedRealtime() / 25 % (int) len) : 0;
        path.moveTo(x0, mid);
        for (float x = x0; x <= xp; x += 2f) {
            path.lineTo(x, mid + amp * (float) Math.sin((x - phase) / len * 2 * Math.PI));
        }
        cv.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        cv.drawCircle(xp, mid, 8f, p);
        return b;
    }

    private static String fmt(long ms) {
        final long s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Opens the player with the lyrics page showing. */
    private static PendingIntent openLyrics(Context c) {
        return PendingIntent.getActivity(c, 22,
                new Intent(c, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                        .putExtra(MainActivity.EXTRA_OPEN_LYRICS, true)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent openPlayer(Context c) {
        return PendingIntent.getActivity(c, 20,
                new Intent(c, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A broadcast to this receiver; it reaches the live player service. */
    private static PendingIntent action(Context c, String what) {
        final Intent i = new Intent(ACTION).setComponent(new ComponentName(c, PlayerWidget.class))
                .putExtra("a", what);
        return PendingIntent.getBroadcast(c, 40 + what.hashCode() % 1000, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A dark shade of the cover's dominant color (the most vivid hue wins, not the muddy average). */
    private static int tintFrom(Bitmap art) {
        final Bitmap sm = Bitmap.createScaledBitmap(art, 32, 32, true);
        final float[] w = new float[12];
        final float[] hs = new float[12], ss = new float[12];
        final float[] hsv = new float[3];
        float avgS = 0, avgV = 0;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                Color.colorToHSV(sm.getPixel(x, y), hsv);
                avgS += hsv[1];
                avgV += hsv[2];
                final float wt = hsv[1] * hsv[2] * hsv[2];
                if (hsv[1] < 0.18f || hsv[2] < 0.15f) continue;
                final int k = Math.min(11, (int) (hsv[0] / 30f));
                w[k] += wt;
                hs[k] += hsv[0] * wt;
                ss[k] += hsv[1] * wt;
            }
        }
        int best = -1;
        float bw = 0;
        for (int k = 0; k < 12; k++) {
            if (w[k] > bw) {
                bw = w[k];
                best = k;
            }
        }
        final float tot = 1024f;
        if (best < 0 || bw < 6f) {
            // grey-ish cover: a neutral dark card
            return Color.HSVToColor(new float[]{0f, 0f, 0.14f + 0.10f * (avgV / tot)});
        }
        final float h = hs[best] / bw;
        final float s = Math.min(0.75f, Math.max(0.35f, ss[best] / bw));
        return Color.HSVToColor(new float[]{h, s, 0.30f});
    }

    private static Bitmap rounded(Bitmap src) {
        final int s = Math.min(src.getWidth(), src.getHeight());
        final Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - s) / 2, (src.getHeight() - s) / 2, s, s);
        final Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(sq, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        final float r = s * 0.16f;
        new Canvas(out).drawRoundRect(new RectF(0, 0, s, s), r, r, p);
        return out;
    }

    private static void save(Context c, Bitmap b) {
        try (FileOutputStream o = new FileOutputStream(new File(c.getCacheDir(), ART_FILE))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        } catch (Exception ignored) {
            // the widget falls back to the app icon
        }
    }
}
