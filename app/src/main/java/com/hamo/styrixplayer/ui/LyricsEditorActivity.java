package com.hamo.styrixplayer.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Db;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Edit, translate, import or export the lyrics of one song. Saved lyrics are kept offline for good. */
public class LyricsEditorActivity extends BaseActivity {

    public static final String EXTRA_SONG_ID = "song_id";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_ARTIST = "artist";
    public static final String EXTRA_ALBUM = "album";
    public static final String EXTRA_DURATION_MS = "duration_ms";

    private static final Pattern LINE_STAMP = Pattern.compile("(?m)^\\s*\\[\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?]");
    private static final Pattern WORD_STAMP = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private long songId;
    private String name = "lyrics";
    private boolean keyboardUp;
    private EditText text;
    private String original = "";
    private String artist = "";
    private String album = "";
    private long durationMs;

    private ActivityResultLauncher<String> importPicker;
    private ActivityResultLauncher<String> exportPicker;
    private ActivityResultLauncher<Intent> syncLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lyrics_editor);
        // The keyboard is not part of the "system bars": pad the bottom by the keyboard too, and give the
        // text the room by hiding the buttons and hint while typing.
        final View tools = findViewById(R.id.le_tools);
        final View hint = findViewById(R.id.le_hint);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.le_root), (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
            boolean keyboard = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            if (keyboard != keyboardUp) {
                keyboardUp = keyboard;
                android.transition.TransitionManager.beginDelayedTransition((ViewGroup) v);
                tools.setVisibility(keyboard ? View.GONE : View.VISIBLE);
                hint.setVisibility(keyboard ? View.GONE : View.VISIBLE);
            }
            return insets;
        });

        songId = getIntent().getLongExtra(EXTRA_SONG_ID, -1);
        String n = getIntent().getStringExtra(EXTRA_NAME);
        if (n != null && !n.trim().isEmpty()) name = n.trim();
        if (songId < 0) {
            finish();
            return;
        }
        String ar = getIntent().getStringExtra(EXTRA_ARTIST);
        String al = getIntent().getStringExtra(EXTRA_ALBUM);
        if (ar != null) artist = ar.trim();
        if (al != null) album = al.trim();
        durationMs = getIntent().getLongExtra(EXTRA_DURATION_MS, 0);
        text = findViewById(R.id.le_text);

        importPicker = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) importFrom(uri);
        });
        exportPicker = registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), uri -> {
            if (uri != null) exportTo(uri);
        });

        syncLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() != RESULT_OK || r.getData() == null) return;
            String t = r.getData().getStringExtra(LyricsSyncActivity.EXTRA_TEXT);
            if (t == null) return;
            text.setText(t);
            Toast.makeText(this, "Timing added. Press Save to keep it.", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.le_sync).setOnClickListener(v -> {
            String t = text.getText().toString();
            if (t.trim().isEmpty()) {
                Toast.makeText(this, "Paste or type the lyrics first, one line per row", Toast.LENGTH_LONG).show();
                return;
            }
            syncLauncher.launch(new Intent(this, LyricsSyncActivity.class)
                    .putExtra(LyricsSyncActivity.EXTRA_SONG_ID, songId)
                    .putExtra(LyricsSyncActivity.EXTRA_NAME, name)
                    .putExtra(LyricsSyncActivity.EXTRA_TEXT, t));
        });
        findViewById(R.id.le_back).setOnClickListener(v -> confirmClose());
        findViewById(R.id.le_cancel).setOnClickListener(v -> confirmClose());
        findViewById(R.id.le_save).setOnClickListener(v -> save());
        // Publishing is the owner's tool: the button stays hidden until a publish key has been entered
        // (long-press the "Edit lyrics" title). Users never see it.
        final View publishBtn = findViewById(R.id.le_publish);
        publishBtn.setVisibility(com.hamo.styrixplayer.data.Prefs.getString(this,
                com.hamo.styrixplayer.lyrics.StyricsPublisher.KEY_PREF, "").isEmpty() ? View.GONE : View.VISIBLE);
        findViewById(R.id.le_title).setOnLongClickListener(v -> {
            askKey(com.hamo.styrixplayer.data.Prefs.getString(this,
                    com.hamo.styrixplayer.lyrics.StyricsPublisher.KEY_PREF, ""), () -> {
                publishBtn.setVisibility(View.VISIBLE);
                Toast.makeText(this, "Publish to Styrics is on", Toast.LENGTH_SHORT).show();
            });
            return true;
        });
        findViewById(R.id.le_publish).setOnClickListener(v -> publish(false));
        findViewById(R.id.le_publish).setOnLongClickListener(v -> {
            publish(true);
            return true;
        });
        findViewById(R.id.le_import).setOnClickListener(v -> importPicker.launch("*/*"));
        findViewById(R.id.le_export).setOnClickListener(v -> exportPicker.launch(safeFileName() + ".lrc"));
        findViewById(R.id.le_strip).setOnClickListener(v -> {
            text.setText(WORD_STAMP.matcher(text.getText().toString()).replaceAll(""));
            Toast.makeText(this, "Word timing cleared", Toast.LENGTH_SHORT).show();
        });

        final Db db = Db.get(this);
        io.execute(() -> {
            Db.LyricsRow row = db.getLyrics(songId);
            String t = "";
            if (row != null) {
                if (row.synced != null && !row.synced.trim().isEmpty()) t = row.synced;
                else if (row.plain != null) t = row.plain;
            }
            final String loaded = t;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                original = loaded;
                text.setText(loaded);
            });
        });

        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                confirmClose();
            }
        });
    }

    @Override
    protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    private String safeFileName() {
        String s = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return s.isEmpty() ? "lyrics" : s;
    }

    private void confirmClose() {
        if (text.getText().toString().equals(original)) {
            finish();
            return;
        }
        new ThemedDialogBuilder(this)
                .setTitle("Discard changes?")
                .setPositiveButton("Discard", (d, w) -> finish())
                .setNegativeButton("Keep editing", null)
                .show();
    }

    private void save() {
        final String t = text.getText().toString().replace("\r\n", "\n").trim();
        final Db db = Db.get(this);
        if (t.isEmpty()) {
            new ThemedDialogBuilder(this)
                    .setTitle("Remove saved lyrics?")
                    .setMessage("The text is empty. The song will look for lyrics online again.")
                    .setPositiveButton("Remove", (d, w) -> io.execute(() -> {
                        db.deleteLyrics(songId);
                        runOnUiThread(this::finishOk);
                    }))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        final boolean timed = LINE_STAMP.matcher(t).find();
        io.execute(() -> {
            if (timed) db.putCustomLyrics(songId, t, null);
            else db.putCustomLyrics(songId, null, t);
            runOnUiThread(this::finishOk);
        });
    }

    /** Sends the text in the box (saved or not) to Styrics. Long press on the button changes the key. */
    private void publish(boolean changeKey) {
        final String t = text.getText().toString().replace("\r\n", "\n").trim();
        String key = com.hamo.styrixplayer.data.Prefs.getString(this,
                com.hamo.styrixplayer.lyrics.StyricsPublisher.KEY_PREF, "");
        if (changeKey || key.isEmpty()) {
            askKey(key, () -> publish(false));
            return;
        }
        if (t.isEmpty()) {
            Toast.makeText(this, "Nothing to publish", Toast.LENGTH_SHORT).show();
            return;
        }
        if (artist.isEmpty() || name.isEmpty() || "lyrics".equals(name)) {
            Toast.makeText(this, "This song has no title or artist", Toast.LENGTH_LONG).show();
            return;
        }
        if (durationMs <= 0) {
            Toast.makeText(this, "The song's length is unknown. Play it once and try again", Toast.LENGTH_LONG).show();
            return;
        }
        final boolean timed = LINE_STAMP.matcher(t).find();
        final boolean hasWord = WORD_STAMP.matcher(t).find();
        final String lineOnly = WORD_STAMP.matcher(t).replaceAll("");
        final String plain = timed ? null : t;
        final String synced = timed ? lineOnly : null;
        final String word = timed && hasWord ? t : null;
        final String k = key;
        Toast.makeText(this, "Publishing...", Toast.LENGTH_SHORT).show();
        io.execute(() -> {
            final String err = com.hamo.styrixplayer.lyrics.StyricsPublisher.publish(k, name, artist, album,
                    durationMs / 1000.0, plain, synced, word);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (err == null) {
                    Toast.makeText(this, "Published. Styrics will now serve these lyrics for this song", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Not published: " + err, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void askKey(String current, Runnable then) {
        final EditText box = new EditText(this);
        box.setHint("Publish key");
        box.setSingleLine(true);
        box.setText(current);
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
        wrap.setPadding(pad, pad / 2, pad, 0);
        wrap.addView(box);
        new ThemedDialogBuilder(this)
                .setTitle("Styrics publish key")
                .setMessage("The key printed when you ran deploy.sh. It stays on this phone.")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    String v = box.getText().toString().trim();
                    com.hamo.styrixplayer.data.Prefs.setString(this,
                            com.hamo.styrixplayer.lyrics.StyricsPublisher.KEY_PREF, v);
                    if (!v.isEmpty()) then.run();
                    else findViewById(R.id.le_publish).setVisibility(View.GONE);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void finishOk() {
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_SONG_ID, songId));
        Toast.makeText(this, "Lyrics saved", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void importFrom(final Uri uri) {
        io.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("can't open file");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 2_000_000) throw new java.io.IOException("file is too big");
                    out.write(buf, 0, n);
                }
                byte[] b = out.toByteArray();
                int off = (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB
                        && (b[2] & 0xFF) == 0xBF) ? 3 : 0;
                final String s = new String(b, off, b.length - off, StandardCharsets.UTF_8);
                runOnUiThread(() -> {
                    text.setText(s);
                    Toast.makeText(this, "Imported. Press Save to keep it.", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Couldn't import: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void exportTo(final Uri uri) {
        final byte[] data = text.getText().toString().getBytes(StandardCharsets.UTF_8);
        io.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new java.io.IOException("can't write file");
                out.write(data);
                runOnUiThread(() -> Toast.makeText(this, "Exported", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Couldn't export: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }
}
