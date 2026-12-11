package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;

import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.data.Db;
import com.hamo.styrixplayer.data.Library;
import com.hamo.styrixplayer.data.Song;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The browse tree that Android Auto (and other media browsers) see: Favorites, Playlists, Albums,
 * Artists and All songs. Songs keep their plain id as media id, so everything else in the player
 * (heart, widget, resume) treats them like any other local song. The list a song was picked from is
 * kept in the item's extras ("ctx"), so tapping a song plays the whole list from there.
 */
final class AutoBrowser {

    static final String ROOT = "root";
    static final String EXTRA_CTX = "ctx";

    private AutoBrowser() {}

    static MediaItem root() {
        return folder(ROOT, "StyrixPlayer", null);
    }

    /** All children of a browsable id (pagination is applied by the caller). Call off the main thread. */
    static List<MediaItem> children(Context c, String parent) {
        Library.ensureLoaded(c);
        final List<MediaItem> out = new ArrayList<>();
        switch (parent) {
            case ROOT:
                out.add(folder("fav", I18n.t("Favorites"), null));
                out.add(folder("pls", I18n.t("Playlists"), null));
                out.add(folder("albums", I18n.t("Albums"), null));
                out.add(folder("artists", I18n.t("Artists"), null));
                out.add(folder("all", I18n.t("All songs"), null));
                return out;
            case "pls":
                for (Db.Playlist p : Db.get(c).playlists()) {
                    out.add(folder("pl:" + p.id, p.name, p.count + " songs"));
                }
                return out;
            case "albums":
            case "artists": {
                final boolean albums = parent.equals("albums");
                final Map<String, Integer> counts = new LinkedHashMap<>();
                final Map<String, Long> firstId = new java.util.HashMap<>();
                final List<Song> all = Library.all();
                for (Song s : all) {
                    final String k = albums ? s.album : s.artist;
                    if (k == null || k.trim().isEmpty()) continue;
                    counts.merge(k, 1, Integer::sum);
                    if (!firstId.containsKey(k)) firstId.put(k, s.id);
                }
                final List<String> keys = new ArrayList<>(counts.keySet());
                Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
                for (String k : keys) {
                    out.add(folder((albums ? "album:" : "artist:") + Uri.encode(k), k, counts.get(k) + " songs",
                            ArtProvider.uri(c, firstId.get(k))));
                }
                return out;
            }
            default:
                for (Song s : songsOf(c, parent)) out.add(songItem(c, s, parent));
                return out;
        }
    }

    /** The songs behind a list id. */
    static List<Song> songsOf(Context c, String ctx) {
        Library.ensureLoaded(c);
        if (ctx == null) return new ArrayList<>();
        if (ctx.equals("fav")) return Library.resolve(Db.get(c).favoriteIds());
        if (ctx.equals("all")) {
            final List<Song> l = Library.all();
            Collections.sort(l, (a, b) -> a.cleanTitle.compareToIgnoreCase(b.cleanTitle));
            return l;
        }
        if (ctx.startsWith("pl:")) {
            try {
                return Library.resolve(Db.get(c).playlistSongIds(Long.parseLong(ctx.substring(3))));
            } catch (NumberFormatException e) {
                return new ArrayList<>();
            }
        }
        final boolean album = ctx.startsWith("album:");
        if (album || ctx.startsWith("artist:")) {
            final String key = Uri.decode(ctx.substring(album ? 6 : 7));
            final List<Song> l = new ArrayList<>();
            for (Song s : Library.all()) {
                if (key.equals(album ? s.album : s.artist)) l.add(s);
            }
            Collections.sort(l, (a, b) -> a.cleanTitle.compareToIgnoreCase(b.cleanTitle));
            return l;
        }
        return new ArrayList<>();
    }

    /** One item by id (a folder, or a song). */
    @Nullable
    static MediaItem item(Context c, String id) {
        if (id.equals(ROOT)) return root();
        switch (id) {
            case "fav": return folder(id, I18n.t("Favorites"), null);
            case "pls": return folder(id, I18n.t("Playlists"), null);
            case "albums": return folder(id, I18n.t("Albums"), null);
            case "artists": return folder(id, I18n.t("Artists"), null);
            case "all": return folder(id, I18n.t("All songs"), null);
            default: break;
        }
        Library.ensureLoaded(c);
        try {
            final Song s = Library.get(Long.parseLong(id));
            return s == null ? null : songItem(c, s, "all");
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Full, playable items (with their file uris) for a list of items a browser sent. */
    static List<MediaItem> resolve(Context c, List<MediaItem> in) {
        Library.ensureLoaded(c);
        final List<MediaItem> out = new ArrayList<>(in.size());
        for (MediaItem m : in) {
            if (m.localConfiguration != null) {
                out.add(m);
                continue;
            }
            try {
                final Song s = Library.get(Long.parseLong(m.mediaId));
                if (s != null) out.add(playable(c, s));
            } catch (NumberFormatException ignored) {
                // not one of ours
            }
        }
        return out;
    }

    /**
     * The list a tapped song came from, as playable items, and the song's place in it. A browser may
     * send only the id (the item's extras are lost on the way), so the list last browsed is the
     * fallback, then All songs.
     */
    static Queue queueFor(Context c, MediaItem tapped, @Nullable String lastCtx) {
        String ctx = tapped.mediaMetadata.extras == null ? null
                : tapped.mediaMetadata.extras.getString(EXTRA_CTX);
        if (ctx == null) ctx = lastCtx;
        final String[] tries = {ctx, "all"};
        for (String t : tries) {
            if (t == null) continue;
            final List<MediaItem> items = new ArrayList<>();
            int index = -1;
            for (Song s : songsOf(c, t)) {
                if (String.valueOf(s.id).equals(tapped.mediaId)) index = items.size();
                items.add(playable(c, s));
            }
            if (index >= 0) return new Queue(items, index);
        }
        return new Queue(resolve(c, Collections.singletonList(tapped)), 0);
    }

    /** Voice search ("play X"): songs whose title, artist or album contains the words. */
    static List<Song> search(Context c, String query) {
        Library.ensureLoaded(c);
        final String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        final List<Song> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        for (Song s : Library.all()) {
            final String hay = (s.cleanTitle + " " + s.artistLine + " " + s.album).toLowerCase(Locale.ROOT);
            if (hay.contains(q)) out.add(s);
        }
        return out;
    }

    static final class Queue {
        final List<MediaItem> items;
        final int index;

        Queue(List<MediaItem> items, int index) {
            this.items = items;
            this.index = index;
        }
    }

    /** A playable song for the car's queue: the usual item, with the cover served by {@link ArtProvider}. */
    static MediaItem playable(Context c, Song s) {
        final MediaItem m = s.toMediaItem();
        return m.buildUpon().setMediaMetadata(
                m.mediaMetadata.buildUpon().setArtworkUri(ArtProvider.uri(c, s.id)).build()).build();
    }

    private static MediaItem folder(String id, String title, @Nullable String subtitle) {
        return folder(id, title, subtitle, null);
    }

    private static MediaItem folder(String id, String title, @Nullable String subtitle, @Nullable Uri art) {
        final MediaMetadata.Builder b = new MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED);
        if (subtitle != null) b.setSubtitle(subtitle);
        if (art != null) b.setArtworkUri(art);
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(b.build()).build();
    }

    private static MediaItem songItem(Context c, Song s, String ctx) {
        final Bundle extras = new Bundle();
        extras.putString(EXTRA_CTX, ctx);
        final MediaMetadata md = new MediaMetadata.Builder()
                .setTitle(s.cleanTitle)
                .setArtist(s.artistLine)
                .setAlbumTitle(s.album)
                .setArtworkUri(ArtProvider.uri(c, s.id))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(extras)
                .build();
        return new MediaItem.Builder().setMediaId(String.valueOf(s.id)).setMediaMetadata(md).build();
    }
}
