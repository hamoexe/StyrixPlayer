package com.hamo.styrixplayer.data;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Playlists that fill themselves from your listening history and library. They have fixed ids far above
 * any real playlist id, are never stored, and cannot be edited.
 */
public final class SmartLists {
    public static final long BASE = 9_000_000_000L;
    public static final long MOST = BASE + 1, WEEK = BASE + 2, RECENT = BASE + 3, NEVER = BASE + 4,
            FORGOTTEN = BASE + 5;
    private static final long[] ORDER = {MOST, WEEK, RECENT, NEVER, FORGOTTEN};
    private static final long DAY = 86_400_000L;
    private static final int LIMIT = 100;

    private SmartLists() {}

    public static boolean is(long id) {
        return id > BASE && id <= FORGOTTEN;
    }

    public static String name(long id) {
        if (id == MOST) return "Most played";
        if (id == WEEK) return "Played this week";
        if (id == RECENT) return "Recently added";
        if (id == NEVER) return "Never played";
        return "Forgotten favorites";
    }

    public static String hint(long id) {
        if (id == MOST) return "Your top songs of all time";
        if (id == WEEK) return "Everything you played in the last 7 days";
        if (id == RECENT) return "The newest songs on your phone";
        if (id == NEVER) return "Songs with no listening history";
        return "Favorites you have not played for 90 days";
    }

    /** The five lists with their current song counts. */
    public static List<Db.Playlist> all(Context c) {
        final List<Db.Playlist> out = new ArrayList<>();
        for (long id : ORDER) out.add(new Db.Playlist(id, name(id), ids(c, id).size()));
        return out;
    }

    /** The songs of one list, in the order they should play. Only songs still in the library. */
    public static List<Long> ids(Context c, long id) {
        final Db db = Db.get(c);
        final List<Song> lib = Library.all();
        final Set<Long> inLib = new HashSet<>();
        for (Song s : lib) inLib.add(s.id);
        final Map<Long, long[]> plays = db.playSummary();   // song id -> {counted plays, last start}
        final long now = System.currentTimeMillis();
        final List<Long> out = new ArrayList<>();

        if (id == MOST) {
            final List<Long> ranked = new ArrayList<>();
            for (Map.Entry<Long, long[]> e : plays.entrySet()) {
                if (e.getValue()[0] > 0 && inLib.contains(e.getKey())) ranked.add(e.getKey());
            }
            Collections.sort(ranked, (a, b) -> Long.compare(plays.get(b)[0], plays.get(a)[0]));
            return ranked.size() > LIMIT ? new ArrayList<>(ranked.subList(0, LIMIT)) : ranked;
        }
        if (id == WEEK) {
            final List<Long> recent = new ArrayList<>();
            for (Map.Entry<Long, long[]> e : plays.entrySet()) {
                if (e.getValue()[1] >= now - 7 * DAY && inLib.contains(e.getKey())) recent.add(e.getKey());
            }
            Collections.sort(recent, (a, b) -> Long.compare(plays.get(b)[1], plays.get(a)[1]));
            return recent;
        }
        if (id == RECENT) {
            // media ids grow as files are added, so the highest ids are the newest songs
            final List<Long> all = new ArrayList<>(inLib);
            Collections.sort(all, Collections.reverseOrder());
            return all.size() > LIMIT ? new ArrayList<>(all.subList(0, LIMIT)) : all;
        }
        if (id == NEVER) {
            for (Song s : lib) {
                final long[] p = plays.get(s.id);
                if (p == null || p[0] == 0) out.add(s.id);
            }
            return out;
        }
        for (long fav : db.favoriteIds()) {
            if (!inLib.contains(fav)) continue;
            final long[] p = plays.get(fav);
            if (p == null || p[1] < now - 90 * DAY) out.add(fav);
        }
        return out;
    }
}
