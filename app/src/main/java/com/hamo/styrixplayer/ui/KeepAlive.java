package com.hamo.styrixplayer.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import com.hamo.styrixplayer.data.Prefs;

import java.util.Locale;

/**
 * Some phones (Xiaomi, POCO, Redmi and others) close music apps in the background after a while, which
 * removes the notification and stops the music. This asks once to let the app run without battery limits
 * and gives Settings a way back to the same screens.
 */
public final class KeepAlive {
    private static final String ASKED = "keepalive_asked";

    private KeepAlive() {}

    public static boolean allowed(Context c) {
        try {
            final PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isXiaomi() {
        final String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        return m.contains("xiaomi") || m.contains("poco") || m.contains("redmi");
    }

    /** The system's "let this app run without battery limits" prompt, or the nearest settings page. */
    public static void openSystem(Activity a) {
        try {
            if (!allowed(a)) {
                a.startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + a.getPackageName())));
                return;
            }
        } catch (Throwable ignored) {
            // try the next one
        }
        try {
            a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // try the next one
        }
        openAppDetails(a);
    }

    /** Xiaomi's own battery screen for this app (set it to "No restrictions"), else the app's details page. */
    public static void openXiaomi(Activity a) {
        try {
            final Intent i = new Intent();
            i.setComponent(new ComponentName("com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"));
            i.putExtra("package_name", a.getPackageName());
            i.putExtra("package_label", "StyrixPlayer");
            a.startActivity(i);
            return;
        } catch (Throwable ignored) {
            // not this ROM version
        }
        openAppDetails(a);
    }

    public static void openAppDetails(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName())));
        } catch (Throwable ignored) {
            // nothing else to open
        }
    }

    /** Shows the question once, the first time music plays on a phone that still has the limits on. */
    public static void maybeAsk(final Activity a) {
        if (a.isFinishing() || a.isDestroyed()) return;
        if (allowed(a) || Prefs.getBool(a, ASKED, false)) return;
        Prefs.setBool(a, ASKED, true);
        final com.google.android.material.dialog.MaterialAlertDialogBuilder b = new ThemedDialogBuilder(a)
                .setTitle("Keep the music going")
                .setMessage("Some phones close music apps in the background after a while. The notification "
                        + "disappears and the music stops. Allow StyrixPlayer to run without battery limits "
                        + "so that does not happen. You can change this later in Settings.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Allow", (d, w) -> openSystem(a));
        if (isXiaomi()) b.setNeutralButton("Xiaomi settings", (d, w) -> openXiaomi(a));
        b.show();
    }
}
