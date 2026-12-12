package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The equalizer: ten peaking filters (frequency, gain and width of each can be changed) plus a
 * preamp, run inside the player's own audio chain by {@link EqProcessor}. Profiles can be saved by
 * name and remembered per output device (a pair of headphones, the car, the speaker), so the right
 * one is picked when that output connects. The master switch is shared with {@link EqEngine}.
 */
public final class ParamEq {

    public static final int N = 10;
    public static final float MAX_DB = 15f;
    public static final float DEFAULT_Q = 1.41f;
    private static final float[] HZ = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};

    public static final String[] BUILTIN = {"Flat", "Bass", "Treble", "Vocal", "Rock", "Pop", "Electronic",
            "Classical", "Loudness"};
    private static final float[][] BUILTIN_DB = {
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {5, 5, 4, 2, 0, 0, 0, 0, 0, 0},
            {0, 0, 0, 0, 0, 1, 2, 4, 5, 6},
            {-2, -2, -1, 0, 2, 3, 3, 2, 0, -1},
            {4, 3, 2, 0, -1, -1, 1, 3, 4, 4},
            {-1, 1, 3, 3, 2, 0, -1, -1, 1, 2},
            {5, 4, 1, 0, -2, 2, 1, 2, 4, 5},
            {3, 2, 1, 1, 0, 0, 0, 1, 2, 3},
            {5, 4, 2, 0, -1, -1, 0, 1, 3, 3},
    };

    /** One set of ten filters and a preamp. */
    public static final class Profile {
        public float pre;
        public final float[] hz = new float[N], db = new float[N], q = new float[N];

        Profile copy() {
            final Profile p = new Profile();
            p.pre = pre;
            System.arraycopy(hz, 0, p.hz, 0, N);
            System.arraycopy(db, 0, p.db, 0, N);
            System.arraycopy(q, 0, p.q, 0, N);
            return p;
        }

        boolean flat() {
            for (int i = 0; i < N; i++) if (Math.abs(db[i]) >= 0.05f) return false;
            return Math.abs(pre) < 0.05f;
        }

        JSONObject toJson() {
            final JSONObject o = new JSONObject();
            try {
                o.put("pre", pre);
                final JSONArray a = new JSONArray();
                for (int i = 0; i < N; i++) {
                    a.put(new JSONArray().put(hz[i]).put(db[i]).put(q[i]));
                }
                o.put("b", a);
            } catch (Exception ignored) {
                // cannot happen with these types
            }
            return o;
        }

        static Profile fromJson(@Nullable JSONObject o) {
            final Profile p = builtin(0);
            if (o == null) return p;
            p.pre = (float) o.optDouble("pre", 0);
            final JSONArray a = o.optJSONArray("b");
            if (a != null) {
                for (int i = 0; i < N && i < a.length(); i++) {
                    final JSONArray r = a.optJSONArray(i);
                    if (r == null) continue;
                    p.hz[i] = clamp((float) r.optDouble(0, HZ[i]), 20f, 20000f);
                    p.db[i] = clamp((float) r.optDouble(1, 0), -MAX_DB, MAX_DB);
                    p.q[i] = clamp((float) r.optDouble(2, DEFAULT_Q), 0.3f, 8f);
                }
            }
            return p;
        }
    }

    /** What the audio thread reads: a snapshot, replaced whole whenever anything changes. */
    static final class Config {
        final boolean active;
        final float gain;
        final float[] hz, db, q;

        Config(boolean active, float gain, float[] hz, float[] db, float[] q) {
            this.active = active;
            this.gain = gain;
            this.hz = hz;
            this.db = db;
            this.q = q;
        }
    }

    private static volatile Config cfg = new Config(false, 1f, new float[N], new float[N], new float[N]);
    private static volatile int version;
    @Nullable private static Profile work;
    private static String curName = "Flat";
    private static boolean dirty;
    private static boolean loaded;

    private ParamEq() {}

    static Config config() {
        return cfg;
    }

    static int version() {
        return version;
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("eq2", Context.MODE_PRIVATE);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static Profile builtin(int i) {
        final Profile p = new Profile();
        for (int b = 0; b < N; b++) {
            p.hz[b] = HZ[b];
            p.db[b] = BUILTIN_DB[i][b];
            p.q[b] = DEFAULT_Q;
        }
        return p;
    }

    // ---- master switch (shared with the old engine, which still drives bass boost) ----

    public static boolean isOn(Context c) {
        return EqEngine.isOn(c);
    }

    public static void setOn(Context c, boolean on) {
        EqEngine.setOn(c, on);
        publish(c);
    }

    // ---- the profile being played ----

    private static synchronized void ensure(Context c) {
        if (loaded) return;
        loaded = true;
        final SharedPreferences s = sp(c);
        curName = s.getString("cur", "Flat");
        dirty = s.getBoolean("dirty", false);
        final String w = s.getString("work", null);
        try {
            work = w == null ? builtin(0) : Profile.fromJson(new JSONObject(w));
        } catch (Exception e) {
            work = builtin(0);
        }
    }

    /** The live profile. Change it in place, then call {@link #edited}. */
    public static synchronized Profile work(Context c) {
        ensure(c);
        return work;
    }

    public static synchronized String curName(Context c) {
        ensure(c);
        return curName;
    }

    public static synchronized boolean isDirty(Context c) {
        ensure(c);
        return dirty;
    }

    /** After the live profile was changed by hand. */
    public static synchronized void edited(Context c) {
        ensure(c);
        dirty = true;
        persist(c);
        publish(c);
    }

    private static void persist(Context c) {
        sp(c).edit().putString("cur", curName).putBoolean("dirty", dirty)
                .putString("work", work.toJson().toString()).apply();
    }

    /** Re-reads everything and (re)publishes it. Call when the service starts. */
    public static synchronized void load(Context c) {
        ensure(c);
        publish(c);
    }

    public static synchronized void publish(Context c) {
        ensure(c);
        final Profile p = work;
        float max = 0;
        for (int i = 0; i < N; i++) max = Math.max(max, p.db[i]);
        // headroom: the loudest boost is taken off the top so boosted music does not clip
        final float gainDb = p.pre - max;
        cfg = new Config(isOn(c) && !p.flat(), (float) Math.pow(10.0, gainDb / 20.0),
                p.hz.clone(), p.db.clone(), p.q.clone());
        version++;
    }

    // ---- saved profiles ----

    public static boolean isBuiltin(String name) {
        for (String b : BUILTIN) if (b.equals(name)) return true;
        return false;
    }

    private static JSONObject saved(Context c) {
        try {
            return new JSONObject(sp(c).getString("profiles", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Built-in names first, then the ones you saved. */
    public static List<String> names(Context c) {
        final List<String> out = new ArrayList<>();
        for (String b : BUILTIN) out.add(b);
        final java.util.Iterator<String> it = saved(c).keys();
        final List<String> mine = new ArrayList<>();
        while (it.hasNext()) mine.add(it.next());
        java.util.Collections.sort(mine, String.CASE_INSENSITIVE_ORDER);
        out.addAll(mine);
        return out;
    }

    /** Loads a profile (built in or saved) as the live one. */
    public static synchronized void use(Context c, String name) {
        ensure(c);
        Profile p = null;
        for (int i = 0; i < BUILTIN.length; i++) if (BUILTIN[i].equals(name)) p = builtin(i);
        if (p == null) {
            final JSONObject o = saved(c).optJSONObject(name);
            if (o != null) p = Profile.fromJson(o);
        }
        if (p == null) return;
        work = p;
        curName = name;
        dirty = false;
        persist(c);
        publish(c);
    }

    /** Saves the live profile under a name (a built-in name is not allowed). */
    public static synchronized boolean saveAs(Context c, String name) {
        ensure(c);
        name = name.trim();
        if (name.isEmpty() || isBuiltin(name)) return false;
        try {
            final JSONObject all = saved(c);
            all.put(name, work.toJson());
            sp(c).edit().putString("profiles", all.toString()).apply();
        } catch (Exception e) {
            return false;
        }
        curName = name;
        dirty = false;
        persist(c);
        return true;
    }

    public static synchronized void delete(Context c, String name) {
        ensure(c);
        if (isBuiltin(name)) return;
        final JSONObject all = saved(c);
        all.remove(name);
        final SharedPreferences.Editor ed = sp(c).edit().putString("profiles", all.toString());
        // forget it for every output too
        for (String k : sp(c).getAll().keySet()) {
            if (k.startsWith("dev:") && name.equals(sp(c).getString(k, ""))) ed.remove(k);
        }
        ed.apply();
        if (name.equals(curName)) use(c, "Flat");
    }

    // ---- per output device ----

    public static boolean autoSwitch(Context c) {
        return sp(c).getBoolean("auto", true);
    }

    public static void setAutoSwitch(Context c, boolean on) {
        sp(c).edit().putBoolean("auto", on).apply();
        if (on) switchForOutput(c);
    }

    /** Which output the sound goes to: "bt:Name", "wired", "usb:Name" or "speaker". */
    public static String deviceKey(Context c) {
        try {
            final AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            String bt = null, usb = null;
            boolean wired = false;
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                switch (d.getType()) {
                    case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                    case AudioDeviceInfo.TYPE_BLE_HEADSET:
                        if (bt == null) bt = String.valueOf(d.getProductName());
                        break;
                    case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                    case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                        wired = true;
                        break;
                    case AudioDeviceInfo.TYPE_USB_HEADSET:
                    case AudioDeviceInfo.TYPE_USB_DEVICE:
                        if (usb == null) usb = String.valueOf(d.getProductName());
                        break;
                    default:
                        break;
                }
            }
            if (bt != null) return "bt:" + bt;
            if (usb != null) return "usb:" + usb;
            if (wired) return "wired";
        } catch (Throwable ignored) {
            // fall through to the speaker
        }
        return "speaker";
    }

    public static String deviceLabel(String key) {
        if (key.startsWith("bt:")) return "Bluetooth: " + key.substring(3);
        if (key.startsWith("usb:")) return "USB: " + key.substring(4);
        if (key.equals("wired")) return "Wired headphones";
        return "Phone speaker";
    }

    @Nullable
    public static String rememberedFor(Context c, String key) {
        final String n = sp(c).getString("dev:" + key, null);
        return n != null && names(c).contains(n) ? n : null;
    }

    public static void remember(Context c, String key, String profile) {
        sp(c).edit().putString("dev:" + key, profile).apply();
    }

    public static void forget(Context c, String key) {
        sp(c).edit().remove("dev:" + key).apply();
    }

    /** Picks the profile remembered for the output in use, if there is one. */
    public static void switchForOutput(Context c) {
        if (!autoSwitch(c)) return;
        final String n = rememberedFor(c, deviceKey(c));
        if (n != null && !(n.equals(curName(c)) && !isDirty(c))) use(c, n);
    }

    private static AudioDeviceCallback watcher;

    /** Service side: follows headphones being plugged in and out. */
    public static synchronized void watchOutputs(final Context c) {
        if (watcher != null) return;
        final Context app = c.getApplicationContext();
        watcher = new AudioDeviceCallback() {
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                switchForOutput(app);
            }

            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                switchForOutput(app);
            }
        };
        try {
            ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE))
                    .registerAudioDeviceCallback(watcher, new Handler(Looper.getMainLooper()));
        } catch (Throwable ignored) {
            watcher = null;
        }
        switchForOutput(app);
    }

    public static synchronized void unwatchOutputs(Context c) {
        if (watcher == null) return;
        try {
            ((AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE))
                    .unregisterAudioDeviceCallback(watcher);
        } catch (Throwable ignored) {
            // already gone
        }
        watcher = null;
    }

    // ---- filter maths (shared by the processor and the graph) ----

    /** Peaking filter coefficients {b0, b1, b2, a1, a2}, already divided by a0 (RBJ cookbook). */
    static double[] coef(float hz, float db, float q, float fs) {
        final double a = Math.pow(10.0, db / 40.0);
        final double w = 2.0 * Math.PI * hz / fs;
        final double alpha = Math.sin(w) / (2.0 * q);
        final double cos = Math.cos(w);
        final double a0 = 1.0 + alpha / a;
        return new double[]{
                (1.0 + alpha * a) / a0, (-2.0 * cos) / a0, (1.0 - alpha * a) / a0,
                (-2.0 * cos) / a0, (1.0 - alpha / a) / a0};
    }

    /** The profile's combined gain in dB at a frequency (what the graph draws). */
    public static float responseDb(Profile p, float hz) {
        final double w = 2.0 * Math.PI * hz / 48000.0;
        double total = 0;
        for (int i = 0; i < N; i++) {
            if (Math.abs(p.db[i]) < 0.05f) continue;
            final double[] k = coef(p.hz[i], p.db[i], p.q[i], 48000f);
            final double c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
            final double nr = k[0] + k[1] * c1 + k[2] * c2, ni = -(k[1] * s1 + k[2] * s2);
            final double dr = 1 + k[3] * c1 + k[4] * c2, di = -(k[3] * s1 + k[4] * s2);
            total += 10.0 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
        }
        return (float) total;
    }
}
