package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.content.SharedPreferences;

/** Measured loudness (LUFS) and peak of each song, kept so a song is only analyzed once. */
final class LoudnessStore {
    private static final String NAME = "loudness";

    private LoudnessStore() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean has(Context c, String id) {
        return sp(c).contains("l" + id);
    }

    static void put(Context c, String id, float lufs, float peak) {
        sp(c).edit().putFloat("l" + id, lufs).putFloat("p" + id, peak).apply();
    }

    /** NaN when the song was not measured. */
    static float lufs(Context c, String id) {
        return sp(c).getFloat("l" + id, Float.NaN);
    }

    static float peak(Context c, String id) {
        return sp(c).getFloat("p" + id, 1f);
    }

    static int count(Context c) {
        int n = 0;
        for (String k : sp(c).getAll().keySet()) if (k.startsWith("l")) n++;
        return n;
    }
}
