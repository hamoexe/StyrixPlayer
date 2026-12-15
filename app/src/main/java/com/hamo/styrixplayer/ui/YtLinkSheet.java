package com.hamo.styrixplayer.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaController;

import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.yt.YouTubeResolver;
import com.hamo.styrixplayer.yt.YtDownloads;
import com.hamo.styrixplayer.yt.YtItem;
import com.hamo.styrixplayer.yt.YtLocal;
import com.hamo.styrixplayer.yt.YtMusicApi;
import com.hamo.styrixplayer.yt.YtTrack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What happens when a YouTube link is opened with StyrixPlayer: a short sheet for the song or the
 * playlist (play, queue, download, or open it in YouTube instead). Also the "download all" for lists.
 */
public final class YtLinkSheet {

    private YtLinkSheet() {}

    @Nullable
    public static Activity activityOf(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    public static void show(final Activity a, final MediaController c, final Uri uri) {
        final String vid = YouTubeResolver.parseVideoId(uri.toString());
        final String list = uri.getQueryParameter("list");
        if (vid != null) {
            video(a, c, uri);
        } else if (list != null && !list.isEmpty()) {
            playlist(a, c, uri, list);
        } else {
            Toast.makeText(a, "This YouTube link can't be opened here", Toast.LENGTH_LONG).show();
            openInYouTube(a, uri);
        }
    }

    /** Opens the link in YouTube (or the browser), never back in this app. */
    public static void openInYouTube(Activity a, Uri uri) {
        try {
            final Intent chooser = Intent.createChooser(new Intent(Intent.ACTION_VIEW, uri), null);
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                    new android.os.Parcelable[]{new ComponentName(a, MainActivity.class)});
            a.startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(a, "No app can open this link", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- one video ----------

    private static void video(final Activity a, final MediaController c, final Uri uri) {
        final Context app = a.getApplicationContext();
        Toast.makeText(a, "Loading\u2026", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                final YouTubeResolver.Info info = YouTubeResolver.resolve(uri.toString());
                final YtTrack t = new YtTrack(info.videoId, info.title, info.author, "",
                        info.durationSec * 1000L, info.coverUrl != null ? info.coverUrl : info.thumbUrl);
                final Map<String, Song> local = YtLocal.match(app, Collections.singletonList(t));
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    final String sub = t.artist + (t.durationMs > 0 ? " \u00B7 " + time(t.durationMs) : "")
                            + (local.containsKey(t.videoId) ? " \u00B7 on your phone" : "");
                    new ThemedDialogBuilder(a)
                            .setTitle(t.title)
                            .setMessage(sub)
                            .setItems(new String[]{"Play now", "Play next", "Add to queue",
                                    local.containsKey(t.videoId) ? "Already on your phone" : "Download to phone",
                                    "Open in YouTube"}, (d, which) -> {
                                final MediaItem item = YtLocal.itemFor(t, local);
                                switch (which) {
                                    case 0:
                                        c.setMediaItem(item);
                                        c.prepare();
                                        c.play();
                                        break;
                                    case 1:
                                    case 2:
                                        if (c.getMediaItemCount() == 0) {
                                            c.setMediaItem(item);
                                            c.prepare();
                                            c.play();
                                        } else if (which == 1) {
                                            c.addMediaItem(c.getCurrentMediaItemIndex() + 1, item);
                                            Toast.makeText(a, "Playing next", Toast.LENGTH_SHORT).show();
                                        } else {
                                            c.addMediaItem(item);
                                            Toast.makeText(a, "Added to queue", Toast.LENGTH_SHORT).show();
                                        }
                                        break;
                                    case 3:
                                        YtDownloads.start(app, t.videoId, t.title, t.artist, t.thumbUrl);
                                        break;
                                    default:
                                        openInYouTube(a, uri);
                                        break;
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, "Couldn't load this link", Toast.LENGTH_LONG).show());
            }
        }, "yt-link").start();
    }

    // ---------- a playlist ----------

    private static void playlist(final Activity a, final MediaController c, final Uri uri, final String list) {
        final Context app = a.getApplicationContext();
        Toast.makeText(a, "Loading playlist\u2026", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                final List<YtItem> got = YtMusicApi.playlist(app, "VL" + list);
                final List<YtTrack> tracks = new ArrayList<>();
                for (YtItem it : got) if (it.isSong()) tracks.add(it.track);
                final Map<String, Song> local = YtLocal.match(app, tracks);
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    if (tracks.isEmpty()) {
                        Toast.makeText(a, "Nothing to play here. The playlist may be private.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    new ThemedDialogBuilder(a)
                            .setTitle("YouTube playlist")
                            .setMessage(tracks.size() + " songs")
                            .setItems(new String[]{"Play all", "Shuffle", "Add all to queue",
                                    "Download all", "Open in YouTube"}, (d, which) -> {
                                if (which == 4) {
                                    openInYouTube(a, uri);
                                    return;
                                }
                                if (which == 3) {
                                    downloadAll(a, "YouTube playlist", tracks);
                                    return;
                                }
                                final List<MediaItem> items = new ArrayList<>();
                                for (YtTrack t : tracks) items.add(YtLocal.itemFor(t, local));
                                if (which == 2 && c.getMediaItemCount() > 0) {
                                    c.addMediaItems(items);
                                    Toast.makeText(a, "Added " + items.size() + " songs", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                if (which == 1) c.setShuffleModeEnabled(true);
                                c.setMediaItems(items, 0, 0);
                                c.prepare();
                                c.play();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, "Couldn't load this playlist", Toast.LENGTH_LONG).show());
            }
        }, "yt-link-list").start();
    }

    // ---------- download all ----------

    /**
     * Asks once, then queues the songs. A song only counts as "already there" when this exact YouTube video was
     * saved before. Songs that merely look the same (same title and artist, a similar length, brackets such as
     * "(Slowed)" ignored) are shown as a separate count, and you choose whether to skip them or get them anyway.
     */
    public static void downloadAll(final Activity a, final String listName, final List<YtTrack> tracks) {
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            final Map<String, Song> local = YtLocal.match(app, tracks);
            final List<YtTrack> fresh = new ArrayList<>();    // not on the phone, not even a lookalike
            final List<YtTrack> lookalike = new ArrayList<>();
            int exact = 0;
            for (YtTrack t : tracks) {
                if (YtLocal.songIdFor(app, t.videoId) > 0) exact++;
                else if (local.containsKey(t.videoId)) lookalike.add(t);
                else fresh.add(t);
            }
            final int exactHave = exact;
            final List<YtTrack> all = new ArrayList<>(fresh);
            all.addAll(lookalike);
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (all.isEmpty()) {
                    Toast.makeText(a, "All " + tracks.size() + " songs are already on your phone",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                final String body = "Found " + tracks.size() + " songs in the list"
                        + (exactHave > 0 ? ", " + exactHave + " already saved from this exact video" : "")
                        + (lookalike.isEmpty() ? "." : ". " + lookalike.size()
                        + " more look like songs you already have (same title and artist).")
                        + " They are saved to Music/StyrixPlayer one after another in the background, "
                        + "with a single notification. Failed songs are retried.";
                final ThemedDialogBuilder b = new ThemedDialogBuilder(a);
                b.setNegativeButton("Cancel", null);
                if (lookalike.isEmpty() || fresh.isEmpty()) {
                    final List<YtTrack> list = lookalike.isEmpty() ? fresh : all;
                    b.setTitle("Download " + list.size() + " songs?").setMessage(body)
                            .setPositiveButton("Download", (d, w) -> start(a, app, listName, list));
                } else {
                    b.setTitle("Download " + all.size() + " songs?").setMessage(body)
                            .setPositiveButton("All " + all.size(), (d, w) -> start(a, app, listName, all))
                            .setNeutralButton("Only new (" + fresh.size() + ")",
                                    (d, w) -> start(a, app, listName, fresh));
                }
                b.show();
            });
        }, "yt-dl-all").start();
    }

    private static void start(Activity a, Context app, String listName, List<YtTrack> list) {
        com.hamo.styrixplayer.yt.BatchDownloadService.enqueue(app, listName, list);
        Toast.makeText(a, "Downloading " + list.size() + " songs\u2026", Toast.LENGTH_SHORT).show();
    }

    private static String time(long ms) {
        final long s = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
