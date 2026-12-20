package com.hamo.styrixplayer;

/**
 * The version shown in Settings > About. The build.gradle in the user's project is not part of the
 * source zip, so the number lives here: bump it (and PROJECT_INFO.md) with every change.
 * Keep build.gradle's versionName / versionCode in step if you want the APK to match.
 */
public final class AppInfo {
    public static final String VERSION_NAME = "1.58.1";
    public static final int VERSION_CODE = 176;

    /** Links shown in the About page. Change TELEGRAM_URL to your channel link. */
    public static final String GITHUB_URL = "https://github.com/hamoexe";
    public static final String TELEGRAM_URL = "https://t.me/h4mo_exe";
    public static final String STYRICS_URL = "https://styrics.pages.dev";

    private AppInfo() {}
}
