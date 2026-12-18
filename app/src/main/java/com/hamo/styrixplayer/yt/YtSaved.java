package com.hamo.styrixplayer.yt;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * YouTube playlists you saved in the app. Two ways to save one:
 * <ul>
 * <li><b>Link only</b>: just the playlist's address. The songs are fetched live every time you open it, so it
 * stays up to date, but it needs the playlist to stay public.</li>
 * <li><b>All songs</b>: the list of songs themselves (title, artist, video id, picture) is kept on the phone.
 * It opens at once, works even if the playlist is later made private or deleted, and can be refreshed.</li>
 * </ul>
 */
public final class YtSaved {
    public static final String ID_PREFIX = "saved:";

    private static final String PREFS = "yt_saved_playlists";
    private static final String KEY = "all";

    public static final class Entry {
        public final String id;
        public String name;
        /** YouTube's browse id for the playlist or album ("VL..."), or null when it was not saved from one. */
        @Nullable public final String browseId;
        /** True when the songs themselves are stored; false when only the link is. */
        public boolean tracksSaved;
        public final List<YtTrack> tracks = new ArrayList<>();
        public long savedAt;

        Entry(String id, String name, @Nullable String browseId) {
            this.id = id;
            this.name = name;
            this.browseId = browseId;
        }
    }

    private YtSaved() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Entry> all(Context c) {
        final List<Entry> out = new ArrayList<>();
        try {
            final JSONArray a = new JSONArray(sp(c).getString(KEY, "[]"));
            for (int i = 0; i < a.length(); i++) {
                final JSONObject o = a.getJSONObject(i);
                final Entry e = new Entry(o.getString("id"), o.optString("name", "Playlist"),
                        o.isNull("browse") ? null : o.optString("browse", null));
                e.tracksSaved = o.optBoolean("tracksSaved", false);
                e.savedAt = o.optLong("savedAt", 0L);
                final JSONArray t = o.optJSONArray("tracks");
                if (t != null) {
                    for (int k = 0; k < t.length(); k++) {
                        final JSONObject j = t.getJSONObject(k);
                        final String th = j.optString("th", "");
                        final YtTrack tr = new YtTrack(j.getString("v"), j.optString("t", ""),
                                j.optString("a", ""), j.optString("al", ""), j.optLong("d", 0L),
                                th.isEmpty() ? null : th);
                        tr.video = j.optBoolean("vid", false);
                        e.tracks.add(tr);
                    }
                }
                out.add(e);
            }
        } catch (Exception ignored) {
            // an unreadable list is treated as empty rather than crashing the page
        }
        return out;
    }

    @Nullable
    public static Entry get(Context c, String id) {
        for (Entry e : all(c)) if (e.id.equals(id)) return e;
        return null;
    }

    /** True when a saved list with this source already exists. */
    public static boolean hasSource(Context c, @Nullable String browseId) {
        if (browseId == null) return false;
        for (Entry e : all(c)) if (browseId.equals(e.browseId)) return true;
        return false;
    }

    private static void write(Context c, List<Entry> list) {
        try {
            final JSONArray a = new JSONArray();
            for (Entry e : list) {
                final JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("name", e.name);
                o.put("browse", e.browseId == null ? JSONObject.NULL : e.browseId);
                o.put("tracksSaved", e.tracksSaved);
                o.put("savedAt", e.savedAt);
                final JSONArray t = new JSONArray();
                for (YtTrack tr : e.tracks) {
                    final JSONObject j = new JSONObject();
                    j.put("v", tr.videoId);
                    j.put("t", tr.title);
                    j.put("a", tr.artist);
                    j.put("al", tr.album);
                    j.put("d", tr.durationMs);
                    j.put("th", tr.thumbUrl == null ? "" : tr.thumbUrl);
                    if (tr.video) j.put("vid", true);
                    t.put(j);
                }
                o.put("tracks", t);
                a.put(o);
            }
            sp(c).edit().putString(KEY, a.toString()).apply();
        } catch (Exception ignored) {
            // nothing sensible to do: the list stays as it was
        }
    }

    /** Saves a new list. {@code tracks} is kept only when {@code keepTracks} is true. Returns it. */
    public static Entry add(Context c, String name, @Nullable String browseId, boolean keepTracks,
                            List<YtTrack> tracks) {
        final List<Entry> list = all(c);
        final Entry e = new Entry("s" + System.currentTimeMillis(), name, browseId);
        e.savedAt = System.currentTimeMillis();
        e.tracksSaved = keepTracks;
        if (keepTracks) e.tracks.addAll(tracks);
        list.add(0, e);
        write(c, list);
        return e;
    }

    /** Replaces the stored songs of a list (a refresh), switching it to "all songs" saved. */
    public static void setTracks(Context c, String id, List<YtTrack> tracks) {
        final List<Entry> list = all(c);
        for (Entry e : list) {
            if (!e.id.equals(id)) continue;
            e.tracks.clear();
            e.tracks.addAll(tracks);
            e.tracksSaved = true;
            e.savedAt = System.currentTimeMillis();
        }
        write(c, list);
    }

    /** Drops the stored songs, so the list only follows the link from now on. */
    public static void dropTracks(Context c, String id) {
        final List<Entry> list = all(c);
        for (Entry e : list) {
            if (!e.id.equals(id)) continue;
            e.tracks.clear();
            e.tracksSaved = false;
        }
        write(c, list);
    }

    public static void rename(Context c, String id, String name) {
        final List<Entry> list = all(c);
        for (Entry e : list) if (e.id.equals(id)) e.name = name;
        write(c, list);
    }

    public static void remove(Context c, String id) {
        final List<Entry> list = all(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(id)) list.remove(i);
        write(c, list);
    }
}
