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

    /** Quick estimate from part of the song; used until the full measurement is done. */
    static boolean hasQuick(Context c, String id) {
        return sp(c).contains("q" + id);
    }

    static void putQuick(Context c, String id, float lufs, float peak) {
        sp(c).edit().putFloat("q" + id, lufs).putFloat("r" + id, peak).apply();
    }

    static float quickLufs(Context c, String id) {
        return sp(c).getFloat("q" + id, Float.NaN);
    }

    static float quickPeak(Context c, String id) {
        return sp(c).getFloat("r" + id, 1f);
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
