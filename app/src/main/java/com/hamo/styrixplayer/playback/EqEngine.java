package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;

import androidx.annotation.Nullable;

/**
 * The equalizer for everything the player plays (local files, downloads and streams). It sits on the
 * player's audio session, so it is global: one set of settings, saved on the phone, re-applied
 * whenever the session changes. The service attaches it, the equalizer dialog edits it.
 */
public final class EqEngine {
    private static final String NAME = "equalizer";

    /** Fallback layout when nothing is attached yet (most phones report exactly these five bands). */
    private static final int[] DEFAULT_HZ = {60, 230, 910, 3600, 14000};
    private static final int DEFAULT_MIN = -1500, DEFAULT_MAX = 1500;

    /** Preset curves as (Hz, dB) points; every device band reads its value from the curve. */
    public static final String[] PRESET_NAMES = {"Flat", "Bass", "Treble", "Vocal", "Rock", "Pop", "Electronic", "Classical"};
    private static final float[][][] PRESETS = {
            {{60, 0}, {14000, 0}},
            {{60, 6}, {230, 4.5f}, {910, 0}, {3600, 0}, {14000, 0}},
            {{60, 0}, {910, 0}, {3600, 3}, {14000, 6}},
            {{60, -2}, {230, 0}, {910, 3}, {3600, 4}, {14000, 0}},
            {{60, 4.5f}, {230, 2.5f}, {910, -1.5f}, {3600, 3}, {14000, 4.5f}},
            {{60, -1.5f}, {230, 2}, {910, 4}, {3600, 2}, {14000, -1}},
            {{60, 5}, {230, 3}, {910, 0}, {3600, 2}, {14000, 4.5f}},
            {{60, 4}, {230, 2.5f}, {910, -1}, {3600, 2.5f}, {14000, 3.5f}},
    };

    @Nullable private static Equalizer eq;
    @Nullable private static BassBoost bass;
    private static int session = -1;

    private EqEngine() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // ---- attaching (service side) ----

    public static synchronized void attach(Context c, int sessionId) {
        if (sessionId <= 0 || (sessionId == session && eq != null)) return;
        release();
        session = sessionId;
        try {
            eq = new Equalizer(0, sessionId);
        } catch (Throwable t) {
            eq = null;
        }
        try {
            bass = new BassBoost(0, sessionId);
        } catch (Throwable t) {
            bass = null;
        }
        apply(c);
    }

    public static synchronized void release() {
        try {
            if (eq != null) eq.release();
        } catch (Throwable ignored) {
            // already gone
        }
        try {
            if (bass != null) bass.release();
        } catch (Throwable ignored) {
            // already gone
        }
        eq = null;
        bass = null;
        session = -1;
    }

    /** Pushes the saved settings onto the audio effects. */
    public static synchronized void apply(Context c) {
        try {
            if (eq != null) {
                for (int i = 0; i < bandCount(); i++) eq.setBandLevel((short) i, (short) level(c, i));
                eq.setEnabled(isOn(c));
            }
            if (bass != null && bass.getStrengthSupported()) {
                bass.setStrength((short) (isOn(c) ? bassStrength(c) : 0));
                bass.setEnabled(isOn(c) && bassStrength(c) > 0);
            }
        } catch (Throwable ignored) {
            // an effect the device refuses must never break playback
        }
    }

    // ---- what the dialog reads ----

    public static synchronized boolean available() {
        return eq != null;
    }

    public static synchronized int bandCount() {
        try {
            return eq != null ? eq.getNumberOfBands() : DEFAULT_HZ.length;
        } catch (Throwable t) {
            return DEFAULT_HZ.length;
        }
    }

    public static synchronized int minLevel() {
        try {
            return eq != null ? eq.getBandLevelRange()[0] : DEFAULT_MIN;
        } catch (Throwable t) {
            return DEFAULT_MIN;
        }
    }

    public static synchronized int maxLevel() {
        try {
            return eq != null ? eq.getBandLevelRange()[1] : DEFAULT_MAX;
        } catch (Throwable t) {
            return DEFAULT_MAX;
        }
    }

    /** Centre frequency of a band in Hz. */
    public static synchronized int bandHz(int band) {
        try {
            if (eq != null) return eq.getCenterFreq((short) band) / 1000;
        } catch (Throwable ignored) {
            // use the default below
        }
        return band < DEFAULT_HZ.length ? DEFAULT_HZ[band] : 1000;
    }

    public static synchronized boolean bassSupported() {
        try {
            return bass != null && bass.getStrengthSupported();
        } catch (Throwable t) {
            return false;
        }
    }

    // ---- saved settings ----

    public static boolean isOn(Context c) {
        return sp(c).getBoolean("on", false);
    }

    public static void setOn(Context c, boolean on) {
        sp(c).edit().putBoolean("on", on).apply();
        apply(c);
    }

    /** Band level in millibel (100 = 1 dB), clamped to what the device allows. */
    public static int level(Context c, int band) {
        int v = sp(c).getInt("band" + band, 0);
        return Math.max(minLevel(), Math.min(maxLevel(), v));
    }

    public static void setLevel(Context c, int band, int millibel) {
        sp(c).edit().putInt("band" + band, millibel).putString("preset", "").apply();
        synchronized (EqEngine.class) {
            try {
                if (eq != null) eq.setBandLevel((short) band, (short) millibel);
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    public static int bassStrength(Context c) {
        return sp(c).getInt("bass", 0);
    }

    public static void setBass(Context c, int strength) {
        sp(c).edit().putInt("bass", strength).apply();
        apply(c);
    }

    public static String preset(Context c) {
        return sp(c).getString("preset", "");
    }

    /** Fills every band from a preset curve (log-frequency interpolation) and saves it. */
    public static void usePreset(Context c, int index) {
        if (index < 0 || index >= PRESETS.length) return;
        float[][] curve = PRESETS[index];
        SharedPreferences.Editor ed = sp(c).edit();
        for (int b = 0; b < bandCount(); b++) {
            float db = curveAt(curve, bandHz(b));
            int mb = Math.round(db * 100f);
            mb = Math.max(minLevel(), Math.min(maxLevel(), mb));
            ed.putInt("band" + b, mb);
        }
        ed.putString("preset", PRESET_NAMES[index]);
        if (index == 0) ed.putInt("bass", 0);
        ed.apply();
        apply(c);
    }

    private static float curveAt(float[][] curve, float hz) {
        if (hz <= curve[0][0]) return curve[0][1];
        for (int i = 1; i < curve.length; i++) {
            if (hz <= curve[i][0]) {
                double a = Math.log(curve[i - 1][0]), b = Math.log(curve[i][0]);
                double t = (Math.log(hz) - a) / (b - a);
                return (float) (curve[i - 1][1] + t * (curve[i][1] - curve[i - 1][1]));
            }
        }
        return curve[curve.length - 1][1];
    }
}
