package com.hamo.styrixplayer.ui;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Prefs;
import com.hamo.styrixplayer.playback.SpectrumTap;
import com.hamo.styrixplayer.yt.YtAuth;

public class SettingsActivity extends BaseActivity {

    private static final String[] THEME_LABELS = {"System default", "Light", "Dark"};
    private static final int[] MIN_LEN_VALUES = {0, 15, 30, 60, 120};
    private static final String[] MIN_LEN_LABELS = {"Show everything", "15 seconds", "30 seconds",
            "1 minute", "2 minutes"};

    private LinearLayout container;
    private TextView ytValue;
    private View ytSignOutRow;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        padSystemBars(findViewById(R.id.settings_root), true, true);
        findViewById(R.id.settings_back).setOnClickListener(v -> finish());
        container = findViewById(R.id.settings_container);

        // ----- Appearance -----
        addSection("Appearance");

        final TextView themeValue = addValueRow("Theme", "Light, dark or follow the system",
                THEME_LABELS[Prefs.getInt(this, Prefs.THEME, 0)]);
        ((View) themeValue.getParent()).setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Theme")
                        .setSingleChoiceItems(THEME_LABELS, Prefs.getInt(this, Prefs.THEME, 0),
                                (dialog, which) -> {
                                    Prefs.setInt(this, Prefs.THEME, which);
                                    themeValue.setText(THEME_LABELS[which]);
                                    dialog.dismiss();
                                    AmbientTheme.reset();
                                    Prefs.applyNightMode(this);
                                })
                        .show());

        final TextView modeValue = addValueRow("Color style",
                AppTheme.MODE_SUMMARIES[AppTheme.mode(this)], AppTheme.MODE_LABELS[AppTheme.mode(this)]);
        ((View) modeValue.getParent()).setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Color style")
                        .setSingleChoiceItems(styleItems(), AppTheme.mode(this), (dialog, which) -> {
                            Prefs.setInt(this, Prefs.COLOR_MODE, which);
                            dialog.dismiss();
                            AmbientTheme.reset();
                            recreateForTheme();
                        })
                        .show());

        final TextView colorValue = addValueRow("Custom color",
                "Used by Custom color, and as the starting color for Ambient",
                hex(AppTheme.customColor(this)));
        ((View) colorValue.getParent()).setOnClickListener(v -> pickColor(colorValue));

        final TextView iconValue = addValueRow("App icon", "Change the icon on your home screen",
                com.hamo.styrixplayer.AppIcons.NAMES[com.hamo.styrixplayer.AppIcons.current(this)]);
        ((View) iconValue.getParent()).setOnClickListener(v -> pickIcon(iconValue));

        final TextView langValue = addValueRow("Language", "Choose language",
                I18n.NAMES[I18n.prefIndex(this)]);
        ((View) langValue.getParent()).setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Language")
                        .setSingleChoiceItems(I18n.NAMES, I18n.prefIndex(this), (dialog, which) -> {
                            I18n.setPref(this, I18n.CODES[which]);
                            dialog.dismiss();
                            recreateForTheme();
                        })
                        .show());

        // ----- Library -----
        addSection("Library");

        final TextView minValue = addValueRow("Hide short audio",
                "Skip clips and sound effects shorter than this", minLenLabel());
        ((View) minValue.getParent()).setOnClickListener(v -> {
            int current = Prefs.getInt(this, Prefs.MIN_LEN, 30);
            int checked = 2;
            for (int i = 0; i < MIN_LEN_VALUES.length; i++) {
                if (MIN_LEN_VALUES[i] == current) checked = i;
            }
            new ThemedDialogBuilder(this)
                    .setTitle("Hide audio shorter than")
                    .setSingleChoiceItems(MIN_LEN_LABELS, checked, (dialog, which) -> {
                        Prefs.setInt(this, Prefs.MIN_LEN, MIN_LEN_VALUES[which]);
                        minValue.setText(minLenLabel());
                        dialog.dismiss();
                    })
                    .show();
        });

        addSwitch("Include voice notes and other audio",
                "Show audio files that are not marked as music (recordings, voice messages). Ringtones and alarms stay hidden.",
                Prefs.SCAN_ALL_AUDIO, false);

        final TextView hiddenValue = addValueRow("Hidden folders",
                "Songs inside these folders are left out of your library", hiddenLabel());
        ((View) hiddenValue.getParent()).setOnClickListener(v -> pickHiddenFolders(hiddenValue));

        final View rescan = inflateRow("Rescan library",
                "Look for new and removed songs now");
        rescan.setOnClickListener(v -> {
            android.widget.Toast.makeText(this, I18n.t("Scanning..."), android.widget.Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                com.hamo.styrixplayer.data.Library.load(getApplicationContext());
                final int n = com.hamo.styrixplayer.data.Library.all().size();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    android.widget.Toast.makeText(this, n + " " + I18n.t("songs"), android.widget.Toast.LENGTH_SHORT).show();
                    hiddenValue.setText(hiddenLabel());
                });
            }).start();
        });

        addSwitch("Clean up song titles",
                "Moves (Slowed), [Remix] and similar into small labels. Applies after a rescan.",
                Prefs.SMART_TITLES, true);

        // ----- Listening stats -----
        addSection("Listening");
        View statsRow = inflateRow("Listening stats", "Time listened, top songs, artists and albums");
        statsRow.setOnClickListener(v -> StatsOverlay.show(this));
        addSwitch("Keep a listening history",
                "Remember what you play and for how long, on this phone only. Turning it off keeps what is already there.",
                Prefs.STATS, true);
        View clearStats = inflateRow("Clear listening history", "Delete everything the stats page is built from");
        clearStats.setOnClickListener(v -> new ThemedDialogBuilder(this)
                .setTitle("Clear listening history?")
                .setMessage("Your stats will start from zero. Songs, playlists and favorites are not touched.")
                .setPositiveButton("Clear", (dd, w) -> new Thread(() ->
                        com.hamo.styrixplayer.data.Db.get(this).clearPlays()).start())
                .setNegativeButton("Cancel", null)
                .show());

        // ----- Playback -----
        addSection("Playback");
        {
            final View kaRow = inflateRow("Keep playing in the background",
                    "Some phones close music apps after a while and the music stops. Allow the app to run without "
                            + "battery limits to stop that." + (KeepAlive.isXiaomi()
                            ? " On Xiaomi also set Battery saver to No restrictions and turn on Autostart." : ""));
            keepValue = kaRow.findViewById(R.id.row_value);
            keepValue.setVisibility(View.VISIBLE);
            keepValue.setText(KeepAlive.allowed(this) ? "Allowed" : "Limited");
            kaRow.setOnClickListener(v -> {
                if (KeepAlive.isXiaomi() && KeepAlive.allowed(this)) KeepAlive.openXiaomi(this);
                else KeepAlive.openSystem(this);
            });
            kaRow.setOnLongClickListener(v -> {
                KeepAlive.openXiaomi(this);
                return true;
            });
        }
        addSwitch("No interruptions",
                "Other apps and notifications never pause the music, and it plays over anything. "
                        + "It still pauses when the headphones it plays on are taken out and continues when the same ones "
                        + "connect again, and pauses while the phone rings or is in a call, continuing when the call ends.",
                Prefs.NO_INTERRUPT, false);
        addSwitch("Smooth speed changes",
                "Speed eases to the new value like a turntable, with a small swing past it, instead of jumping.", Prefs.SMOOTH_SPEED, true);
        addSwitch("Skip silence",
                "Cuts long quiet stretches inside songs, like silent gaps and pauses. Crossfade timing can be a little less exact.",
                Prefs.SKIP_SILENCE, false);
        addHeadsetRow("Headset: double press", "Two quick presses of the headset or car button", Prefs.HS_DOUBLE, "next");
        addHeadsetRow("Headset: triple press", "Three quick presses", Prefs.HS_TRIPLE, "prev");
        addHeadsetRow("Headset: press and hold", "Holding the button down (some headsets send this to the voice assistant instead)",
                Prefs.HS_LONG, "none");
        addSwitch("Resume where you left off",
                "Restore your queue and position when the app starts", Prefs.RESUME, true);
        final TextView xfValue = addValueRow("Crossfade",
                "Blends the end of a song into the next one. Off keeps gapless playback. "
                        + "Turn it off if you prefer gapless.", xfLabel());
        ((View) xfValue.getParent()).setOnClickListener(v -> pickCrossfade(xfValue));
        addSwitch("Also fade when I skip",
                "Crossfade when you tap next, previous or pick a song. Off: skipping is instant, and only the end of a song fades.",
                Prefs.XF_SKIP, false);
        final View xfLog = inflateRow("Crossfade log",
                "What the crossfade did during the last songs. Send it if a fade sounds wrong.");
        xfLog.setOnClickListener(v -> new ThemedDialogBuilder(this)
                .setTitle("Crossfade log")
                .setMessage(com.hamo.styrixplayer.playback.Crossfader.log())
                .setPositiveButton("OK", null)
                .show());
        addSwitch("Normalize volume",
                "Brings quiet and loud songs to the same loudness. Each local song is measured once in the "
                        + "background, so a new song may play unchanged for a few seconds.",
                Prefs.NORMALIZE, false);
        final TextView normValue = addValueRow("Target loudness",
                "How loud songs end up. -14 is what most streaming apps use; lower is quieter.", normLabel());
        ((View) normValue.getParent()).setOnClickListener(v -> pickNormTarget(normValue));
        final View normRow = inflateRow("Measure all songs", normStatus());
        normSummary = normRow.findViewById(R.id.row_summary);
        normRow.setOnClickListener(v -> {
            com.hamo.styrixplayer.playback.Normalizer.analyzeAll(this);
            normSummary.removeCallbacks(normPoll);
            normSummary.post(normPoll);
        });
        addSwitch("Remember speed per song",
                "Each song keeps the playback speed you set for it", Prefs.SPEED_PER_TRACK, false);
        addLocalLyricsSwitch();
        addSwitch("Lyrics in the car",
                "While Android Auto is connected, the current lyric line is shown as the song title.",
                Prefs.CAR_LYRICS, true);
        final View artLog = inflateRow("Car cover log",
                "Which covers Android Auto asked for and what happened. Send it if covers are missing in the car.");
        artLog.setOnClickListener(v -> new ThemedDialogBuilder(this)
                .setTitle("Car cover log")
                .setMessage(com.hamo.styrixplayer.playback.ArtProvider.log())
                .setPositiveButton("OK", null)
                .show());
        addSwitch("Most played part",
                "Shows a small graph above the seek bar of the parts of a song you replay most.",
                Prefs.HEATMAP, true);
        addSwitch("Audio visualizer",
                "Bars above the seek bar that dance to the music.", Prefs.VISUALIZER, false);
        final TextView vizValue = addValueRow("Visualizer style",
                "Bars or line, how strongly it reacts, and which frequencies it shows",
                I18n.t(Prefs.getInt(this, Prefs.VIZ_STYLE, 0) == 1 ? "Line" : "Bars"));
        ((View) vizValue.getParent()).setOnClickListener(v -> tweakVisualizer(vizValue));
        addSwitch("Color mesh background",
                "The player background takes a different color in every corner of the cover. Off: blurred cover.",
                Prefs.BG_MESH, true);
        final TextView ambientValue = addValueRow("Video ambient speed",
                "How closely the player colors follow the video. Faster looks more alive but uses more battery.",
                ambientLabel());
        ((View) ambientValue.getParent()).setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Video ambient speed")
                        .setSingleChoiceItems(AMBIENT_LABELS, Prefs.videoAmbient(this), (dialog, which) -> {
                            Prefs.setInt(this, Prefs.VIDEO_AMBIENT, which);
                            ambientValue.setText(ambientLabel());
                            dialog.dismiss();
                        })
                        .show());
        addInvertedSwitch("Pitch changes with speed",
                "On: classic slowed / sped-up sound. Off: original pitch.", Prefs.KEEP_PITCH, true);

        // ----- YouTube -----
        addSection("YouTube");
        ytValue = addValueRow("YouTube account",
                "Sign in to browse and stream your YouTube Music library", ytLabel());
        ((View) ytValue.getParent()).setOnClickListener(v -> {
            if (!YtAuth.isSignedIn(this)) {
                startActivity(new android.content.Intent(this, YtLoginActivity.class));
            }
        });
        ytSignOutRow = inflateRow("Sign out of YouTube",
                "Removes your account from this app. Streaming still works.");
        ytSignOutRow.setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Sign out of YouTube?")
                        .setPositiveButton("Sign out", (d, w) -> {
                            YtAuth.signOut(this);
                            updateYtRows();
                        })
                        .setNegativeButton("Cancel", null)
                        .show());
        updateYtRows();

        // ----- Cache -----
        addSection("Cache");
        final TextView cacheValue = addValueRow("Music cache",
                "Keeps songs you stream so they replay instantly, even offline. Bigger sizes apply "
                        + "the next time the app starts.", cacheLabel());
        ((View) cacheValue.getParent()).setOnClickListener(v -> {
            int current = Prefs.getInt(this, Prefs.MUSIC_CACHE_MB, com.hamo.styrixplayer.playback.MusicCache.DEFAULT_MB);
            int checked = 2;
            for (int i = 0; i < CACHE_MB.length; i++) if (CACHE_MB[i] == current) checked = i;
            new ThemedDialogBuilder(this)
                    .setTitle("Music cache size")
                    .setSingleChoiceItems(CACHE_LABELS, checked, (dialog, which) -> {
                        Prefs.setInt(this, Prefs.MUSIC_CACHE_MB, CACHE_MB[which]);
                        cacheValue.setText(cacheLabel());
                        dialog.dismiss();
                    })
                    .show();
        });
        final View clearRow = inflateRow("Clear cache", cacheUsage());
        clearRow.setOnClickListener(v ->
                new ThemedDialogBuilder(this)
                        .setTitle("Clear cached songs and covers?")
                        .setPositiveButton("Clear", (d, w) -> {
                            com.hamo.styrixplayer.playback.MusicCache.clear(this);
                            ArtLoader.clearArtCache(this);
                            ((TextView) clearRow.findViewById(R.id.row_summary)).setText(cacheUsage());
                        })
                        .setNegativeButton("Cancel", null)
                        .show());

        // ----- Backup -----
        addSection("Backup");
        View backRow = inflateRow("Back up",
                "Saves your playlists, liked songs, lyrics, settings and YouTube login to a file. Keep the file private.");
        backRow.setOnClickListener(v -> {
            if (!com.hamo.styrixplayer.yt.YtAuth.isSignedIn(this)) { startBackup(true); return; }
            String who = com.hamo.styrixplayer.yt.YtAuth.accountName(this);
            new ThemedDialogBuilder(this)
                    .setTitle("Your YouTube login is in this backup")
                    .setMessage(I18n.t("You are signed in to YouTube") + (who.isEmpty() ? "" : " (" + who + ")")
                            + ". " + I18n.t("The backup file will contain your login: anyone who has the file can use your YouTube account. Keep it private. Do not share it or put it anywhere public.")
                            + "\n\n" + I18n.t("You can also leave the login out and sign in again after restoring."))
                    .setPositiveButton("Include login", (d, w) -> startBackup(true))
                    .setNeutralButton("Leave login out", (d, w) -> startBackup(false))
                    .setNegativeButton("Cancel", null)
                    .show();
        });
        View restoreRow = inflateRow("Restore", "Put a backup file back. Replaces what is in the app now.");
        restoreRow.setOnClickListener(v -> new ThemedDialogBuilder(this)
                .setTitle("Restore backup?")
                .setMessage("Your current playlists, liked songs, settings and YouTube login are replaced by the ones in the file. The app restarts afterwards.")
                .setPositiveButton("Choose file", (d, w) -> backupPicker.launch(new String[]{"*/*"}))
                .setNegativeButton("Cancel", null)
                .show());

        // ----- About -----
        addSection("Updates");
        addSwitch("Check for updates", "Looks for a new version when the app opens (at most twice a day).",
                Prefs.UPDATE_CHECK, true);
        View checkRow = inflateRow("Check now", "See if a newer version is available");
        checkRow.setOnClickListener(v -> com.hamo.styrixplayer.update.Updater.check(this, true));

        addSection("About");
        View aboutRow = inflateRow("StyrixPlayer", "Version " + com.hamo.styrixplayer.AppInfo.VERSION_NAME
                + " (build " + com.hamo.styrixplayer.AppInfo.VERSION_CODE + ")");
        aboutRow.setOnClickListener(v -> AboutOverlay.show(this));
    }

    private final androidx.activity.result.ActivityResultLauncher<String> backupSaver =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.CreateDocument(),
                    uri -> { if (uri != null) runBackup(uri); });
    private final androidx.activity.result.ActivityResultLauncher<String[]> backupPicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    uri -> { if (uri != null) runRestore(uri); });

    private boolean backupWithLogin = true;

    private void startBackup(boolean withLogin) {
        backupWithLogin = withLogin;
        backupSaver.launch("StyrixPlayer-backup-"
                + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".zip");
    }

    private void runBackup(android.net.Uri uri) {
        final boolean withLogin = backupWithLogin;
        final android.content.Context app = getApplicationContext();
        android.widget.Toast.makeText(this, I18n.t("Saving backup…"), android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String err = null;
            try (java.io.OutputStream o = getContentResolver().openOutputStream(uri)) {
                com.hamo.styrixplayer.data.Backup.write(app, o, withLogin);
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final String fail = err;
            runOnUiThread(() -> android.widget.Toast.makeText(this,
                    fail == null ? I18n.t("Backup saved") : I18n.t("Backup failed") + ": " + fail,
                    android.widget.Toast.LENGTH_LONG).show());
        }).start();
    }

    private void runRestore(android.net.Uri uri) {
        final android.content.Context app = getApplicationContext();
        android.widget.Toast.makeText(this, I18n.t("Restoring…"), android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            com.hamo.styrixplayer.data.Backup.Result res = null;
            String err = null;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                res = com.hamo.styrixplayer.data.Backup.restore(app, in);
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final com.hamo.styrixplayer.data.Backup.Result ok = res;
            final String fail = err;
            runOnUiThread(() -> {
                if (ok == null) {
                    android.widget.Toast.makeText(this, I18n.t("Restore failed") + ": " + fail,
                            android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                new ThemedDialogBuilder(this)
                        .setTitle("Backup restored")
                        .setMessage(ok.playlists + " " + I18n.t("playlists") + ", " + ok.favorites + " "
                                + I18n.t("liked songs") + ", " + ok.files + " " + I18n.t("cover photos") + ".")
                        .setCancelable(false)
                        .setPositiveButton("Restart app", (d, w) -> com.hamo.styrixplayer.data.Backup.restart(this))
                        .show();
            });
        }).start();
    }

    private static final int[] CACHE_MB = {0, 256, 512, 1024, 2048, 4096};
    private static final String[] CACHE_LABELS = {"Off", "256 MB", "512 MB", "1 GB", "2 GB", "4 GB"};

    private static final String[] AMBIENT_LABELS = {"Calm", "Normal", "Fast", "Live (with the video)"};

    private String ambientLabel() {
        return AMBIENT_LABELS[Prefs.videoAmbient(this)];
    }

    private String cacheLabel() {
        int cur = Prefs.getInt(this, Prefs.MUSIC_CACHE_MB, com.hamo.styrixplayer.playback.MusicCache.DEFAULT_MB);
        for (int i = 0; i < CACHE_MB.length; i++) if (CACHE_MB[i] == cur) return CACHE_LABELS[i];
        return cur + " MB";
    }

    private String cacheUsage() {
        long songs = com.hamo.styrixplayer.playback.MusicCache.usedBytes(this);
        long covers = ArtLoader.artCacheBytes(this);
        return "Using " + mb(songs) + " for songs and " + mb(covers) + " for covers";
    }

    private static String mb(long bytes) {
        return bytes < 1024 * 1024 ? "0 MB" : (bytes / (1024 * 1024)) + " MB";
    }

    private CharSequence[] styleItems() {
        CharSequence[] items = new CharSequence[AppTheme.MODE_LABELS.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = AppTheme.MODE_LABELS[i] + "\n" + AppTheme.MODE_SUMMARIES[i];
        }
        return items;
    }

    private static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    private static String hz(float v) {
        // centre of the band at that position (bands are log-spaced from LOW_HZ to HIGH_HZ)
        double pos = (v / 100.0 * (SpectrumTap.BANDS - 1) + 0.5) / SpectrumTap.BANDS;
        double f = SpectrumTap.LOW_HZ * Math.pow(SpectrumTap.HIGH_HZ / SpectrumTap.LOW_HZ, pos);
        return f >= 1000 ? String.format(java.util.Locale.US, "%.1f kHz", f / 1000.0)
                : Math.round(f) + " Hz";
    }

    private TextView vizLabel(String text, float d) {
        TextView t = new TextView(this);
        t.setText(I18n.t(text));
        t.setTextSize(14);
        t.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        t.setPadding(0, (int) (14 * d), 0, 0);
        return t;
    }

    /** Live preview plus the visualizer tweaks: style, sensitivity, smoothness, frequency range. */
    private void tweakVisualizer(final TextView valueView) {
        final float d = getResources().getDisplayMetrics().density;
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (24 * d), (int) (8 * d), (int) (24 * d), (int) (4 * d));

        final VisualizerView preview = new VisualizerView(this);
        col.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (72 * d)));
        TextView hint = new TextView(this);
        hint.setText(I18n.t("Play a song to see the preview."));
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(hint);

        col.addView(vizLabel("Style", d));
        final com.google.android.material.button.MaterialButtonToggleGroup group =
                new com.google.android.material.button.MaterialButtonToggleGroup(this);
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        final String[] styles = {"Bars", "Line"};
        for (int i = 0; i < 2; i++) {
            com.google.android.material.button.MaterialButton b = new com.google.android.material.button.MaterialButton(
                    this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setId(View.generateViewId());
            b.setText(I18n.t(styles[i]));
            group.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (i == Prefs.getInt(this, Prefs.VIZ_STYLE, 0)) group.check(b.getId());
        }
        group.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            int idx = g.indexOfChild(g.findViewById(id));
            Prefs.setInt(this, Prefs.VIZ_STYLE, idx);
            valueView.setText(I18n.t(styles[idx]));
            preview.reload();
        });
        col.addView(group);

        col.addView(vizLabel("Sensitivity", d));
        final com.google.android.material.slider.Slider gain = new com.google.android.material.slider.Slider(this);
        gain.setValueFrom(0); gain.setValueTo(100); gain.setStepSize(1);
        gain.setValue(Prefs.getInt(this, Prefs.VIZ_GAIN, 35));
        gain.addOnChangeListener((s, v, user) -> {
            Prefs.setInt(this, Prefs.VIZ_GAIN, (int) v);
            preview.reload();
        });
        col.addView(gain);

        col.addView(vizLabel("Smoothness", d));
        final com.google.android.material.slider.Slider smooth = new com.google.android.material.slider.Slider(this);
        smooth.setValueFrom(0); smooth.setValueTo(100); smooth.setStepSize(1);
        smooth.setValue(Prefs.getInt(this, Prefs.VIZ_SMOOTH, 50));
        smooth.addOnChangeListener((s, v, user) -> {
            Prefs.setInt(this, Prefs.VIZ_SMOOTH, (int) v);
            preview.reload();
        });
        col.addView(smooth);

        col.addView(vizLabel("Sync with the sound", d));
        TextView syncHint = new TextView(this);
        syncHint.setText(I18n.t("Move right if the bars are ahead of the music, left if they are behind. In milliseconds."));
        syncHint.setTextSize(12);
        syncHint.setAlpha(0.7f);
        syncHint.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(syncHint);
        final com.google.android.material.slider.Slider sync = new com.google.android.material.slider.Slider(this);
        sync.setValueFrom(-300); sync.setValueTo(1500); sync.setStepSize(10);
        sync.setValue(Math.max(-300, Math.min(1500, Prefs.getInt(this, Prefs.VIZ_SYNC, -300))));
        sync.addOnChangeListener((s, v, user) -> {
            Prefs.setInt(this, Prefs.VIZ_SYNC, (int) v);
            preview.reload();
        });
        col.addView(sync);

        col.addView(vizLabel("Frequency range", d));
        TextView rangeHint = new TextView(this);
        rangeHint.setText(I18n.t("Move the ends to hide the lows or highs. Voices sit around 300 Hz to 3 kHz."));
        rangeHint.setTextSize(12);
        rangeHint.setAlpha(0.7f);
        rangeHint.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(rangeHint);
        final com.google.android.material.slider.RangeSlider freq = new com.google.android.material.slider.RangeSlider(this);
        freq.setValueFrom(0); freq.setValueTo(100); freq.setStepSize(1);
        freq.setMinSeparationValue(10);
        freq.setValues((float) Prefs.getInt(this, Prefs.VIZ_LO, 0), (float) Prefs.getInt(this, Prefs.VIZ_HI, 100));
        freq.setLabelFormatter(v -> hz(v));
        freq.addOnChangeListener((s, v, user) -> {
            java.util.List<Float> vals = s.getValues();
            Prefs.setInt(this, Prefs.VIZ_LO, Math.round(vals.get(0)));
            Prefs.setInt(this, Prefs.VIZ_HI, Math.round(vals.get(1)));
            preview.reload();
        });
        col.addView(freq);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(col);
        final androidx.appcompat.app.AlertDialog box = new ThemedDialogBuilder(this)
                .setTitle("Visualizer style")
                .setView(scroll)
                .setNeutralButton("Reset", null)
                .setPositiveButton("Done", null)
                .show();
        // Reset keeps the dialog open so the preview shows the defaults at once
        box.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            gain.setValue(35);
            smooth.setValue(50);
            freq.setValues(0f, 100f);
        });
    }

    /** Swatches plus a hex field. Picking a color switches to Custom unless Ambient is on. */
    private void pickIcon(final TextView valueView) {
        final int cur = com.hamo.styrixplayer.AppIcons.current(this);
        final float d = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), (int) (4 * d));
        final androidx.appcompat.app.AlertDialog[] box = new androidx.appcompat.app.AlertDialog[1];
        LinearLayout tiles = null;
        final int perRow = 3;
        final int count = com.hamo.styrixplayer.AppIcons.NAMES.length;
        for (int i = 0; i < count; i++) {
            final int idx = i;
            if (i % perRow == 0) {
                tiles = new LinearLayout(this);
                tiles.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(tiles);
            }
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            tile.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
            android.widget.ImageView img = new android.widget.ImageView(this);
            img.setImageResource(com.hamo.styrixplayer.AppIcons.PREVIEWS[i]);
            tile.addView(img, new LinearLayout.LayoutParams((int) (64 * d), (int) (64 * d)));
            TextView name = new TextView(this);
            name.setText(I18n.t(com.hamo.styrixplayer.AppIcons.NAMES[i]));
            name.setTextSize(13);
            name.setGravity(android.view.Gravity.CENTER);
            name.setPadding(0, (int) (6 * d), 0, 0);
            name.setTextColor(MaterialColors.getColor(this,
                    i == cur ? com.google.android.material.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorOnSurface, 0));
            if (i == cur) name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
            tile.addView(name);
            tile.setOnClickListener(v -> {
                if (idx != cur) {
                    com.hamo.styrixplayer.AppIcons.set(this, idx);
                    valueView.setText(com.hamo.styrixplayer.AppIcons.NAMES[idx]);
                    android.widget.Toast.makeText(this,
                            I18n.t("Icon changed. Your launcher may take a moment to update."),
                            android.widget.Toast.LENGTH_LONG).show();
                }
                if (box[0] != null) box[0].dismiss();
            });
            tiles.addView(tile, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        for (int k = count % perRow; k != 0 && k < perRow; k++) {
            tiles.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        box[0] = new ThemedDialogBuilder(this).setTitle("App icon").setView(row).show();
    }

    private void pickColor(final TextView valueView) {
        final float d = getResources().getDisplayMetrics().density;
        final int[] chosen = {AppTheme.customColor(this)};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        box.setPadding(pad, (int) (8 * d), pad, 0);

        final android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setText(hex(chosen[0]));
        input.setHint("#RRGGBB");

        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(6);
        for (final int c : AppTheme.SWATCHES) {
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(c);
            dot.setBackground(g);
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.width = (int) (42 * d);
            lp.height = (int) (42 * d);
            lp.setMargins((int) (4 * d), (int) (4 * d), (int) (4 * d), (int) (4 * d));
            dot.setOnClickListener(v -> {
                chosen[0] = c;
                input.setText(hex(c));
            });
            grid.addView(dot, lp);
        }
        box.addView(grid);
        box.addView(input);

        new ThemedDialogBuilder(this)
                .setTitle("Custom color")
                .setView(box)
                .setPositiveButton("Apply", (dialog, w) -> {
                    int color;
                    try {
                        String t = input.getText().toString().trim();
                        color = android.graphics.Color.parseColor(t.startsWith("#") ? t : "#" + t);
                    } catch (IllegalArgumentException e) {
                        Toast.makeText(this, "Use a color like #7C4DFF",
                                android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Prefs.setInt(this, Prefs.CUSTOM_COLOR, color | 0xFF000000);
                    if (AppTheme.mode(this) != AppTheme.MODE_AMBIENT) {
                        Prefs.setInt(this, Prefs.COLOR_MODE, AppTheme.MODE_CUSTOM);
                    }
                    valueView.setText(hex(color));
                    recreateForTheme();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String ytLabel() {
        return YtAuth.isSignedIn(this) ? "Signed in" : "Signed out";
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ytValue != null) updateYtRows();
        if (keepValue != null) keepValue.setText(KeepAlive.allowed(this) ? "Allowed" : "Limited");
        syncLocalLyricsSwitch();
    }

    private TextView keepValue;

    private void updateYtRows() {
        ytValue.setText(ytLabel());
        ytSignOutRow.setVisibility(YtAuth.isSignedIn(this) ? View.VISIBLE : View.GONE);
    }

    private TextView normSummary;
    private final Runnable normPoll = new Runnable() {
        @Override
        public void run() {
            if (normSummary == null) return;
            normSummary.setText(normStatus());
            if (com.hamo.styrixplayer.playback.Normalizer.pending() > 0) normSummary.postDelayed(this, 800);
        }
    };

    private String normLabel() {
        return com.hamo.styrixplayer.playback.Normalizer.target(this) + " LUFS";
    }

    private String normStatus() {
        int done = com.hamo.styrixplayer.playback.Normalizer.analyzed(this);
        int total = com.hamo.styrixplayer.data.Library.isLoaded() ? com.hamo.styrixplayer.data.Library.all().size() : 0;
        int pending = com.hamo.styrixplayer.playback.Normalizer.pending();
        return I18n.t("Measures every song now instead of when it first plays.") + " "
                + done + (total > 0 ? " / " + total : "") + (pending > 0 ? " (" + pending + " left)" : "");
    }

    private void pickNormTarget(final TextView valueView) {
        final float d = getResources().getDisplayMetrics().density;
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (24 * d), (int) (16 * d), (int) (24 * d), (int) (8 * d));
        final TextView label = new TextView(this);
        label.setTextSize(22);
        label.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(label);
        final com.google.android.material.slider.Slider slider = new com.google.android.material.slider.Slider(this);
        slider.setValueFrom(-20f);
        slider.setValueTo(-8f);
        slider.setStepSize(1f);
        slider.setValue(Math.max(-20, Math.min(-8, com.hamo.styrixplayer.playback.Normalizer.target(this))));
        col.addView(slider);
        label.setText(normLabel());
        slider.addOnChangeListener((sl, v, user) -> {
            Prefs.setInt(this, Prefs.NORM_TARGET, Math.round(v));
            label.setText(normLabel());
            valueView.setText(normLabel());
            com.hamo.styrixplayer.playback.Normalizer.refresh();
        });
        new ThemedDialogBuilder(this)
                .setTitle("Target loudness")
                .setView(col)
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    protected void onPause() {
        com.hamo.styrixplayer.playback.Normalizer.refresh();
        com.hamo.styrixplayer.playback.PlaybackService.refreshSkipSilence();
        com.hamo.styrixplayer.playback.PlaybackService.refreshInterruptions();
        if (normSummary != null) normSummary.removeCallbacks(normPoll);
        super.onPause();
    }

    private String xfLabel() {
        long ms = com.hamo.styrixplayer.playback.Crossfader.fadeMs(this);
        if (ms <= 0) return "Off";
        return (ms % 1000 == 0 ? String.valueOf(ms / 1000) : String.format(java.util.Locale.US, "%.1f", ms / 1000f))
                + " sec";
    }

    /** Slider from Off to 12 seconds in half-second steps. */
    private void pickCrossfade(final TextView valueView) {
        final float d = getResources().getDisplayMetrics().density;
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (24 * d), (int) (16 * d), (int) (24 * d), (int) (8 * d));
        final TextView label = new TextView(this);
        label.setTextSize(22);
        label.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(label);
        final com.google.android.material.slider.Slider slider = new com.google.android.material.slider.Slider(this);
        slider.setValueFrom(0f);
        slider.setValueTo(12f);
        slider.setStepSize(0.5f);
        slider.setValue(Math.min(12f, com.hamo.styrixplayer.playback.Crossfader.fadeMs(this) / 1000f));
        col.addView(slider);
        TextView hint = new TextView(this);
        hint.setText(I18n.t("0 is off (normal gapless playback). Short songs use a shorter fade on their own."));
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0));
        col.addView(hint);
        final Runnable show = () -> label.setText(slider.getValue() <= 0 ? I18n.t("Off")
                : String.format(java.util.Locale.US, "%.1f", slider.getValue()) + " " + I18n.t("seconds"));
        show.run();
        slider.addOnChangeListener((sl, v, user) -> {
            Prefs.setInt(this, Prefs.CROSSFADE_MS, Math.round(v * 1000f));
            show.run();
            valueView.setText(xfLabel());
        });
        new ThemedDialogBuilder(this)
                .setTitle("Crossfade length")
                .setView(col)
                .setPositiveButton("OK", null)
                .show();
    }

    private static final String[] HS_CODES = {"play", "next", "prev", "fav", "shuffle", "repeat", "fwd", "back", "none"};
    private static final String[] HS_LABELS = {"Play / pause", "Next song", "Previous song", "Favorite this song",
            "Shuffle on / off", "Repeat mode", "Forward 15 seconds", "Back 15 seconds", "Do nothing"};

    private static String hsLabel(String code) {
        for (int i = 0; i < HS_CODES.length; i++) if (HS_CODES[i].equals(code)) return HS_LABELS[i];
        return HS_LABELS[HS_LABELS.length - 1];
    }

    /** A row that picks what a headset button gesture does. */
    private void addHeadsetRow(final String title, String summary, final String key, final String def) {
        final TextView value = addValueRow(title, summary, hsLabel(Prefs.getString(this, key, def)));
        ((View) value.getParent()).setOnClickListener(v -> {
            final String cur = Prefs.getString(this, key, def);
            int checked = HS_CODES.length - 1;
            for (int i = 0; i < HS_CODES.length; i++) if (HS_CODES[i].equals(cur)) checked = i;
            new ThemedDialogBuilder(this)
                    .setTitle(title)
                    .setSingleChoiceItems(HS_LABELS, checked, (dialog, which) -> {
                        Prefs.setString(this, key, HS_CODES[which]);
                        value.setText(HS_LABELS[which]);
                        dialog.dismiss();
                    })
                    .show();
        });
    }

    private String hiddenLabel() {
        final int n = com.hamo.styrixplayer.data.Library.excluded(this).size();
        return n == 0 ? I18n.t("None") : n + " " + I18n.t(n == 1 ? "folder" : "folders");
    }

    /** A list of every folder with music in it; tick the ones to leave out. */
    private void pickHiddenFolders(final TextView value) {
        new Thread(() -> {
            com.hamo.styrixplayer.data.Library.ensureLoaded(getApplicationContext());
            final java.util.TreeMap<String, Integer> counts = com.hamo.styrixplayer.data.Library.folderCounts();
            final java.util.List<String> hidden = com.hamo.styrixplayer.data.Library.excluded(this);
            for (String h : hidden) if (!counts.containsKey(h)) counts.put(h, 0);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (counts.isEmpty()) {
                    android.widget.Toast.makeText(this, I18n.t("No folders found yet"), android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                final String[] names = counts.keySet().toArray(new String[0]);
                final String[] labels = new String[names.length];
                final boolean[] on = new boolean[names.length];
                for (int i = 0; i < names.length; i++) {
                    labels[i] = names[i] + "  (" + counts.get(names[i]) + ")";
                    on[i] = hidden.contains(names[i]);
                }
                new ThemedDialogBuilder(this)
                        .setTitle("Hide these folders")
                        .setMultiChoiceItems(labels, on, (d, which, checked) -> on[which] = checked)
                        .setPositiveButton("Done", (d, w) -> {
                            final java.util.List<String> chosen = new java.util.ArrayList<>();
                            for (int i = 0; i < names.length; i++) if (on[i]) chosen.add(names[i]);
                            com.hamo.styrixplayer.data.Library.setExcluded(this, chosen);
                            value.setText(hiddenLabel());
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }).start();
    }

    private String minLenLabel() {
        int current = Prefs.getInt(this, Prefs.MIN_LEN, 30);
        for (int i = 0; i < MIN_LEN_VALUES.length; i++) {
            if (MIN_LEN_VALUES[i] == current) return i == 0 ? "Off" : MIN_LEN_LABELS[i];
        }
        return current + " sec";
    }

    private String versionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v != null ? v : "";
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // ---------- row builders ----------

    /** The card the current section's rows go into. */
    private LinearLayout card;

    private static int sectionIcon(String text) {
        switch (text) {
            case "Appearance": return R.drawable.ic_tune;
            case "Library": return R.drawable.ic_music_note;
            case "Playback": return R.drawable.ic_play;
            case "YouTube": return R.drawable.ic_youtube;
            case "Cache": return R.drawable.ic_download;
            case "Updates": return R.drawable.ic_upload;
            default: return R.drawable.ic_check;
        }
    }

    /** A bold heading with a colored icon, then a rounded card that holds the section's rows. */
    private void addSection(String text) {
        final float d = getResources().getDisplayMetrics().density;
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);

        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setBackgroundResource(R.drawable.bg_section_icon);
        icon.setImageResource(sectionIcon(text));
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(
                icon, com.google.android.material.R.attr.colorOnPrimaryContainer)));
        int ip = (int) (8 * d);
        icon.setPadding(ip, ip, ip, ip);
        head.addView(icon, new LinearLayout.LayoutParams((int) (36 * d), (int) (36 * d)));

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        t.setTextColor(MaterialColors.getColor(t, com.google.android.material.R.attr.colorOnSurface));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart((int) (12 * d));
        head.addView(t, tl);

        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.setMargins(0, (int) (8 * d), 0, (int) (4 * d));
        head.setPadding((int) (6 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        final android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        head.setBackgroundResource(tv.resourceId);
        head.setClickable(true);
        container.addView(head, hl);

        final android.widget.ImageView chev = new android.widget.ImageView(this);
        chev.setImageResource(R.drawable.ic_expand_more);
        chev.setImageTintList(android.content.res.ColorStateList.valueOf(MaterialColors.getColor(
                chev, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        head.addView(chev, new LinearLayout.LayoutParams((int) (28 * d), (int) (28 * d)));

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_settings_card);
        card.setClipToOutline(true);
        card.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        container.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // One section open at a time, all closed at first, so the page stays short.
        final LinearLayout mine = card;
        card.setVisibility(View.GONE);
        cards.add(mine);
        chevrons.add(chev);
        head.setOnClickListener(v -> {
            final boolean open = mine.getVisibility() != View.VISIBLE;
            final android.transition.Transition tr = new android.transition.AutoTransition();
            tr.setDuration(280);
            android.transition.TransitionManager.beginDelayedTransition(container, tr);
            for (int i = 0; i < cards.size(); i++) {
                final boolean me = cards.get(i) == mine && open;
                cards.get(i).setVisibility(me ? View.VISIBLE : View.GONE);
                chevrons.get(i).animate().rotation(me ? 180f : 0f).setDuration(280).start();
            }
            if (open && container.getParent() instanceof android.widget.ScrollView) {
                final android.widget.ScrollView sv = (android.widget.ScrollView) container.getParent();
                sv.postDelayed(() -> sv.smoothScrollTo(0, Math.max(0, head.getTop() - (int) (8 * d))), 300);
            }
        });
    }

    private final java.util.List<LinearLayout> cards = new java.util.ArrayList<>();
    private final java.util.List<View> chevrons = new java.util.ArrayList<>();

    private View inflateRow(String title, String summary) {
        LinearLayout into = card != null ? card : container;
        View row = LayoutInflater.from(this).inflate(R.layout.row_setting, into, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        ((TextView) row.findViewById(R.id.row_summary)).setText(summary);
        into.addView(row);
        return row;
    }

    private TextView addValueRow(String title, String summary, String value) {
        View row = inflateRow(title, summary);
        TextView v = row.findViewById(R.id.row_value);
        v.setText(value);
        v.setVisibility(View.VISIBLE);
        return v;
    }

    private void addSwitch(String title, String summary, String key, boolean def) {
        View row = inflateRow(title, summary);
        MaterialSwitch sw = row.findViewById(R.id.row_switch);
        sw.setVisibility(View.VISIBLE);
        sw.setSaveEnabled(false); // every row shares one view id: restored state would hit them all
        AppTheme.tintSwitch(sw);
        sw.setChecked(Prefs.getBool(this, key, def));
        sw.setOnCheckedChangeListener((b, checked) -> Prefs.setBool(this, key, checked));
        row.setOnClickListener(v -> sw.toggle());
    }

    /** .lrc files next to the songs; reading them outside the media library needs all-files access. */
    private void addLocalLyricsSwitch() {
        View row = inflateRow("Lyrics files next to songs",
                "Uses a .lrc file with the same name as the song, in the same folder (myMusic.m4a and myMusic.lrc). Needs all-files access.");
        MaterialSwitch sw = row.findViewById(R.id.row_switch);
        sw.setVisibility(View.VISIBLE);
        sw.setSaveEnabled(false);
        AppTheme.tintSwitch(sw);
        localLyricsSwitch = sw;
        syncLocalLyricsSwitch();
        sw.setOnCheckedChangeListener((b, checked) -> {
            Prefs.setBool(this, Prefs.LOCAL_LYRICS, checked);
            if (checked && !com.hamo.styrixplayer.lyrics.LocalLyrics.canRead()) {
                com.hamo.styrixplayer.lyrics.LocalLyrics.askAccess(this);
            }
        });
        row.setOnClickListener(v -> sw.toggle());
    }

    private MaterialSwitch localLyricsSwitch;

    /** On only while the app really has all-files access (a restored backup or a revoked permission turns it off). */
    private void syncLocalLyricsSwitch() {
        if (localLyricsSwitch == null) return;
        boolean on = Prefs.getBool(this, Prefs.LOCAL_LYRICS, false);
        if (on && !com.hamo.styrixplayer.lyrics.LocalLyrics.canRead()) {
            on = false;
            Prefs.setBool(this, Prefs.LOCAL_LYRICS, false);
        }
        if (localLyricsSwitch.isChecked() != on) localLyricsSwitch.setChecked(on);
    }

    /** A switch whose position is the opposite of the stored value (stored: "keep pitch"). */
    private void addInvertedSwitch(String title, String summary, String key, boolean storedDefault) {
        View row = inflateRow(title, summary);
        MaterialSwitch sw = row.findViewById(R.id.row_switch);
        sw.setVisibility(View.VISIBLE);
        sw.setSaveEnabled(false);
        AppTheme.tintSwitch(sw);
        sw.setChecked(!Prefs.getBool(this, key, storedDefault));
        sw.setOnCheckedChangeListener((b, checked) -> Prefs.setBool(this, key, !checked));
        row.setOnClickListener(v -> sw.toggle());
    }

    private void addInfoRow(String title, String summary) {
        View row = inflateRow(title, summary);
        row.setBackground(null);
    }
}
