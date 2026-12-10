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
import android.view.KeyEvent;
import android.widget.RemoteViews;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.ui.ArtLoader;
import com.hamo.styrixplayer.ui.MainActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home-screen widget: cover, title, artist, previous / play-pause / next. It is drawn from a small
 * saved state (title, artist, playing, cover, color), so it also shows the last song when the app is
 * not running. The player service calls {@link #push} whenever the song or play state changes.
 * The buttons send media-button presses to the player service, exactly like the notification does.
 */
public class PlayerWidget extends AppWidgetProvider {

    private static final String PREFS = "widget";
    private static final String ART_FILE = "widget_art.png";
    private static final int ART_PX = 240;
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static String lastArtId = "";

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
    public static void push(final Context ctx, @Nullable final Player player) {
        final Context app = ctx.getApplicationContext();
        if (player == null || !hasWidgets(app)) return;
        final MediaItem item = player.getCurrentMediaItem();
        final boolean playing = player.isPlaying()
                || (player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_BUFFERING);
        final String id = item == null ? "" : item.mediaId;
        final String title = item == null || item.mediaMetadata.title == null ? "" : item.mediaMetadata.title.toString();
        final String artist = item == null || item.mediaMetadata.artist == null ? "" : item.mediaMetadata.artist.toString();
        final Uri songUri = item != null && item.localConfiguration != null ? item.localConfiguration.uri : null;
        final Uri artUri = item == null ? null : item.mediaMetadata.artworkUri;
        EXEC.execute(() -> {
            final SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            final SharedPreferences.Editor ed = sp.edit()
                    .putString("title", title).putString("artist", artist)
                    .putBoolean("playing", playing);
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

        final RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_player);
        v.setTextViewText(R.id.w_title, title.isEmpty() ? I18n.t("Nothing playing") : title);
        v.setTextViewText(R.id.w_artist, artist);
        v.setImageViewResource(R.id.w_play, playing ? R.drawable.ic_w_pause : R.drawable.ic_w_play);

        Bitmap art = null;
        if (sp.getBoolean("hasArt", false)) {
            art = BitmapFactory.decodeFile(new File(c.getCacheDir(), ART_FILE).getPath());
        }
        if (art != null) v.setImageViewBitmap(R.id.w_art, art);
        else v.setImageViewResource(R.id.w_art, R.mipmap.ic_launcher);
        final int tint = sp.getInt("color", 0);
        v.setInt(R.id.w_bg, "setColorFilter", tint != 0 ? tint : Color.parseColor("#FF1D1B24"));

        final PendingIntent open = openPlayer(c);
        v.setOnClickPendingIntent(R.id.w_art, open);
        v.setOnClickPendingIntent(R.id.w_text_area, open);
        v.setOnClickPendingIntent(R.id.w_prev, live ? media(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS) : open);
        v.setOnClickPendingIntent(R.id.w_play, live
                ? media(c, playing ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY) : open);
        v.setOnClickPendingIntent(R.id.w_next, live ? media(c, KeyEvent.KEYCODE_MEDIA_NEXT) : open);
        m.updateAppWidget(ids, v);
    }

    private static PendingIntent openPlayer(Context c) {
        return PendingIntent.getActivity(c, 20,
                new Intent(c, MainActivity.class)
                        .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The same kind of intent the notification buttons send to the player service. */
    private static PendingIntent media(Context c, int keyCode) {
        final Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(new ComponentName(c, PlaybackService.class))
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        return PendingIntent.getForegroundService(c, 30 + keyCode, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A dark version of the cover's average color, used as the widget background. */
    private static int tintFrom(Bitmap art) {
        final Bitmap one = Bitmap.createScaledBitmap(art, 1, 1, true);
        final int px = one.getPixel(0, 0);
        final float[] hsv = new float[3];
        Color.colorToHSV(px, hsv);
        hsv[1] = Math.min(hsv[1], 0.55f);
        hsv[2] = 0.30f;
        return Color.HSVToColor(hsv);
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
