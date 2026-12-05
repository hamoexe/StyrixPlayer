package com.hamo.styrixplayer.ui;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.media3.session.MediaController;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.data.Prefs;
import com.hamo.styrixplayer.lyrics.LrcParser;
import com.hamo.styrixplayer.lyrics.Lyrics;
import com.hamo.styrixplayer.lyrics.StyricsAdmin;
import com.hamo.styrixplayer.lyrics.StyricsPublisher;
import com.hamo.styrixplayer.playback.PlayerConnection;
import com.hamo.styrixplayer.yt.YtItem;
import com.hamo.styrixplayer.yt.YtMusicApi;
import com.hamo.styrixplayer.yt.YtTrack;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owner-only: listen to a song with the lyrics Styrics holds for it, then approve or reject them.
 * Opened from the admin page (styrics://review/ID or styrics://review/pending). Finds the song on
 * YouTube Music by title + artist, picks the version closest in length, and plays it here.
 */
public class StyricsReviewActivity extends BaseActivity {

    private static final Pattern VIDEO_ID = Pattern.compile("(?:v=|youtu\\.be/|embed/|shorts/|^)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$");

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private PlayerConnection connection;
    @Nullable private MediaController controller;
    @Nullable private YtTrack waitingToPlay;

    private String key = "";
    private final List<Long> queue = new ArrayList<>();
    private int idx;
    @Nullable private JSONObject row;
    private long rowId;
    private final List<YtTrack> cands = new ArrayList<>();
    private int candIdx;
    private int loadToken;          // drops answers of a row we already left

    private TextView title, sub, status, pos, counter;
    private LyricsView lyricsView;
    private MaterialButton playBtn, approveBtn, rejectBtn;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (controller != null) {
                playBtn.setText(controller.isPlaying() ? "Pause" : "Play");
                pos.setText(fmt(controller.getCurrentPosition()) + " / " + fmt(Math.max(0, controller.getDuration())));
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        key = Prefs.getString(this, StyricsPublisher.KEY_PREF, "");
        begin(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        begin(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        connection = new PlayerConnection(this);
        connection.connect(c -> {
            controller = c;
            if (waitingToPlay != null) { play(waitingToPlay); waitingToPlay = null; }
        });
        ui.post(ticker);
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(ticker);
        if (isFinishing() && controller != null) controller.pause();
        if (connection != null) connection.release();
        controller = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    // ---------- screen ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private MaterialButton button(String text, boolean outlined, View.OnClickListener l) {
        MaterialButton b = outlined
                ? new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                : new MaterialButton(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private void buildUi() {
        int ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int soft = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);
        int bg = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        counter = new TextView(this);
        counter.setTextColor(soft);
        counter.setTextSize(13);
        root.addView(counter);

        title = new TextView(this);
        title.setTextColor(ink);
        title.setTextSize(22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setMaxLines(2);
        root.addView(title);

        sub = new TextView(this);
        sub.setTextColor(soft);
        sub.setTextSize(14);
        root.addView(sub);

        status = new TextView(this);
        status.setTextColor(soft);
        status.setTextSize(13);
        status.setPadding(0, dp(8), 0, dp(4));
        root.addView(status);

        LinearLayout pick = new LinearLayout(this);
        pick.setOrientation(LinearLayout.HORIZONTAL);
        pick.addView(button("Other version", true, v -> nextCandidate()), weight());
        pick.addView(button("Paste link", true, v -> askLink()), weight());
        root.addView(pick);

        FrameLayout box = new FrameLayout(this);
        lyricsView = new LyricsView(this);
        lyricsView.setTextColor(ink);
        lyricsView.setCallbacks(new LyricsView.Callbacks() {
            @Override public long positionMs() { return controller != null ? Math.max(0, controller.getCurrentPosition()) : 0; }
            @Override public boolean isPlaying() { return controller != null && controller.isPlaying(); }
            @Override public float speed() { return controller != null ? controller.getPlaybackParameters().speed : 1f; }
            @Override public void onSeek(long positionMs) { if (controller != null) controller.seekTo(positionMs); }
            @Override public void onLongPress() { }
        });
        box.addView(lyricsView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bp.topMargin = dp(8);
        root.addView(box, bp);

        LinearLayout play = new LinearLayout(this);
        play.setOrientation(LinearLayout.HORIZONTAL);
        play.setGravity(Gravity.CENTER_VERTICAL);
        playBtn = button("Play", true, v -> {
            if (controller == null) return;
            if (controller.isPlaying()) controller.pause(); else controller.play();
        });
        play.addView(playBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pos = new TextView(this);
        pos.setTextColor(soft);
        pos.setPadding(dp(12), 0, 0, 0);
        play.addView(pos);
        root.addView(play);

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setPadding(0, dp(8), 0, 0);
        rejectBtn = button("Reject", true, v -> decide("reject"));
        approveBtn = button("Approve", false, v -> decide("approve"));
        acts.addView(rejectBtn, weight());
        acts.addView(button("Skip", true, v -> next()), weight());
        acts.addView(approveBtn, weight());
        root.addView(acts);

        setContentView(root);
        padSystemBars(root, true, true);
    }

    // ---------- flow ----------

    private void begin(Intent intent) {
        if (key.isEmpty()) {
            askKey(() -> begin(intent));
            return;
        }
        Uri u = intent == null ? null : intent.getData();
        final String last = u == null || u.getLastPathSegment() == null ? "pending" : u.getLastPathSegment();
        status.setText("Loading...");
        io.execute(() -> {
            try {
                List<Long> ids = StyricsAdmin.pending(key);
                long first = -1;
                try { first = Long.parseLong(last); } catch (NumberFormatException ignored) { /* "pending" */ }
                final List<Long> q = new ArrayList<>();
                if (first > 0) q.add(first);
                for (Long i : ids) if (i != first) q.add(i);
                ui.post(() -> {
                    if (isDestroyed()) return;
                    queue.clear();
                    queue.addAll(q);
                    if (queue.isEmpty()) {
                        Toast.makeText(this, "Nothing waiting for review", Toast.LENGTH_LONG).show();
                        finish();
                        return;
                    }
                    open(0);
                });
            } catch (java.io.IOException e) {
                fail(e.getMessage());
            }
        });
    }

    private void fail(String message) {
        final String msg = message == null ? "Failed" : message;
        ui.post(() -> {
            if (isDestroyed()) return;
            status.setText(msg);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            if ("Wrong publish key".equals(msg)) askKey(() -> begin(getIntent()));
        });
    }

    private void open(int i) {
        idx = i;
        rowId = queue.get(i);
        final int token = ++loadToken;
        counter.setText((i + 1) + " of " + queue.size());
        title.setText("");
        sub.setText("");
        status.setText("Loading...");
        lyricsView.showLoading();
        if (controller != null) controller.pause();
        io.execute(() -> {
            try {
                final JSONObject r = StyricsAdmin.get(key, rowId);
                ui.post(() -> { if (token == loadToken && !isDestroyed()) showRow(r, token); });
            } catch (java.io.IOException e) {
                fail(e.getMessage());
            }
        });
    }

    private static String str(JSONObject o, String k) {
        return o.isNull(k) ? "" : o.optString(k, "");
    }

    private void showRow(JSONObject r, int token) {
        row = r;
        final String t = str(r, "trackName"), a = str(r, "artistName");
        final double dur = r.optDouble("duration", 0);
        final boolean mine = "own".equals(str(r, "source"));
        title.setText(t);
        sub.setText(a + " · " + fmt((long) (dur * 1000)) + " · " + (mine ? "yours" : r.optInt("approved", 0) == 1 ? "approved" : r.optInt("approved", 0) == -1 ? "rejected" : "waiting"));
        approveBtn.setVisibility(mine ? View.GONE : View.VISIBLE);
        rejectBtn.setVisibility(mine ? View.GONE : View.VISIBLE);

        String word = str(r, "wordLyrics"), synced = str(r, "syncedLyrics"), plain = str(r, "plainLyrics");
        Lyrics l;
        if (!word.isEmpty() || !synced.isEmpty()) {
            List<LrcParser.Line> lines = LrcParser.parse(!word.isEmpty() ? word : synced);
            l = lines.isEmpty() ? Lyrics.of(Lyrics.State.NOT_FOUND) : new Lyrics(Lyrics.State.SYNCED, lines, 0);
        } else if (!plain.isEmpty()) {
            l = new Lyrics(Lyrics.State.PLAIN, LrcParser.fromPlain(plain), 0);
        } else {
            l = Lyrics.of(Lyrics.State.NOT_FOUND);
        }
        lyricsView.setLyrics(l);

        status.setText("Finding the song on YouTube...");
        cands.clear();
        candIdx = 0;
        final long wantMs = (long) (dur * 1000);
        io.execute(() -> {
            try {
                List<YtItem> found = YtMusicApi.search(this, t + " " + a);
                final List<YtTrack> list = new ArrayList<>();
                for (YtItem it : found) if (it.isSong() && it.track != null) list.add(it.track);
                Collections.sort(list, (x, y) -> Long.compare(Math.abs(x.durationMs - wantMs), Math.abs(y.durationMs - wantMs)));
                ui.post(() -> {
                    if (token != loadToken || isDestroyed()) return;
                    cands.addAll(list.size() > 8 ? list.subList(0, 8) : list);
                    if (cands.isEmpty()) status.setText("No match on YouTube. Use Paste link.");
                    else play(cands.get(0));
                });
            } catch (Exception e) {
                ui.post(() -> { if (token == loadToken && !isDestroyed()) status.setText("YouTube search failed. Use Paste link."); });
            }
        });
    }

    private void play(YtTrack t) {
        long want = row == null ? 0 : (long) (row.optDouble("duration", 0) * 1000);
        long diff = t.durationMs - want;
        status.setText("Playing: " + t.title + " – " + t.artist + " (" + fmt(t.durationMs) + ", "
                + (Math.abs(diff) <= 3000 ? "same length" : (diff > 0 ? "+" : "-") + (Math.abs(diff) / 1000) + " s: lyrics will not line up")
                + ")");
        if (controller == null) { waitingToPlay = t; return; }
        controller.setMediaItem(t.toMediaItem());
        controller.prepare();
        controller.play();
    }

    private void nextCandidate() {
        if (cands.isEmpty()) { Toast.makeText(this, "No other version", Toast.LENGTH_SHORT).show(); return; }
        candIdx = (candIdx + 1) % cands.size();
        play(cands.get(candIdx));
    }

    private void askLink() {
        final EditText box = new EditText(this);
        box.setHint("YouTube link or video id");
        box.setSingleLine(true);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(box);
        new ThemedDialogBuilder(this)
                .setTitle("Play this video instead")
                .setView(wrap)
                .setPositiveButton("Play", (d, w) -> {
                    Matcher m = VIDEO_ID.matcher(box.getText().toString().trim());
                    if (!m.find() || row == null) {
                        Toast.makeText(this, "Not a YouTube link", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    YtTrack t = new YtTrack(m.group(1), str(row, "trackName"), str(row, "artistName"),
                            str(row, "albumName"), (long) (row.optDouble("duration", 0) * 1000), null);
                    cands.add(0, t);
                    candIdx = 0;
                    play(t);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void decide(String state) {
        final long id = rowId;
        io.execute(() -> {
            try {
                StyricsAdmin.set(key, id, state);
                ui.post(() -> {
                    if (isDestroyed()) return;
                    Toast.makeText(this, "approve".equals(state) ? "Approved" : "Rejected", Toast.LENGTH_SHORT).show();
                    next();
                });
            } catch (java.io.IOException e) {
                fail(e.getMessage());
            }
        });
    }

    private void next() {
        if (idx + 1 < queue.size()) {
            open(idx + 1);
        } else {
            Toast.makeText(this, "All reviewed", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void askKey(Runnable then) {
        final EditText box = new EditText(this);
        box.setHint("Publish key");
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(box);
        new ThemedDialogBuilder(this)
                .setTitle("Styrics publish key")
                .setMessage("The key printed when you ran deploy.sh. It stays on this phone.")
                .setView(wrap)
                .setCancelable(false)
                .setPositiveButton("Save", (d, w) -> {
                    key = box.getText().toString().trim();
                    Prefs.setString(this, StyricsPublisher.KEY_PREF, key);
                    if (!key.isEmpty()) then.run(); else finish();
                })
                .setNegativeButton("Cancel", (d, w) -> finish())
                .show();
    }
}
