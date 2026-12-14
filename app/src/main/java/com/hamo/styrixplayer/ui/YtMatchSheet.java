package com.hamo.styrixplayer.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.data.Song;
import com.hamo.styrixplayer.yt.YtItem;
import com.hamo.styrixplayer.yt.YtLinks;
import com.hamo.styrixplayer.yt.YtMusicApi;
import com.hamo.styrixplayer.yt.YtTrack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Finds the YouTube video that belongs to a song on the phone, so it can be shared exactly. Only
 * videos with the same title and nearly the same length are offered; you pick one once and the
 * choice is kept.
 */
public final class YtMatchSheet {

    public interface Picked {
        void onPicked(String videoId);
    }

    /** A search result and how well it fits. */
    private static final class Cand {
        final YtTrack t;
        final long diffMs;          // -1 when the length of either side is unknown
        final boolean title;

        Cand(YtTrack t, long diffMs, boolean title) {
            this.t = t;
            this.diffMs = diffMs;
            this.title = title;
        }
    }

    private YtMatchSheet() {}

    /** Shares the song's YouTube link, asking which video it is first when that is not known yet. */
    public static void share(final Activity a, final Song song) {
        final String id = YtLinks.get(a, song.id);
        if (id != null) {
            YtLinks.shareText(a, YtLinks.songText(song.cleanTitle.isEmpty() ? song.title : song.cleanTitle,
                    song.artist, id));
            return;
        }
        pick(a, song, v -> YtLinks.shareText(a, YtLinks.songText(
                song.cleanTitle.isEmpty() ? song.title : song.cleanTitle, song.artist, v)));
    }

    public static void pick(final Activity a, final Song song, final Picked cb) {
        Toast.makeText(a, "Searching YouTube…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<Cand> all = new ArrayList<>();
            String error = null;
            try {
                all.addAll(search(a, song));
            } catch (Exception e) {
                error = "Couldn't reach YouTube. Check your connection.";
            }
            final String err = error;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                if (err != null) {
                    Toast.makeText(a, err, Toast.LENGTH_LONG).show();
                    return;
                }
                final List<Cand> close = new ArrayList<>();
                for (Cand c : all) if (c.title && (c.diffMs < 0 || c.diffMs <= 5000)) close.add(c);
                if (!close.isEmpty()) {
                    showList(a, song, close, "Which video is this?", cb);
                } else if (all.isEmpty()) {
                    Toast.makeText(a, "Nothing found on YouTube for this song", Toast.LENGTH_LONG).show();
                } else {
                    new ThemedDialogBuilder(a)
                            .setTitle("No exact match")
                            .setMessage("No YouTube video has the same title and length as this song.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Show all results", (d, w) ->
                                    showList(a, song, all, "All results", cb))
                            .show();
                }
            });
        }, "yt-match").start();
    }

    private static List<Cand> search(Context c, Song song) throws Exception {
        final String title = song.cleanTitle.isEmpty() ? song.title : song.cleanTitle;
        final String artist = song.artist == null ? "" : song.artist;
        final boolean knownArtist = !artist.isEmpty() && !artist.toLowerCase(Locale.ROOT).contains("unknown");
        final List<YtItem> items = YtMusicApi.search(c, knownArtist ? title + " " + artist : title);
        final List<Cand> out = new ArrayList<>();
        final String[] mine = {song.cleanTitle, song.title, song.rawTitle};
        for (YtItem it : items) {
            if (!it.isSong()) continue;
            final YtTrack t = it.track;
            boolean same = false;
            for (String m : mine) same |= similar(t.title, m);
            final long diff = song.durationMs > 0 && t.durationMs > 0
                    ? Math.abs(song.durationMs - t.durationMs) : -1;
            out.add(new Cand(t, diff, same));
        }
        Collections.sort(out, (x, y) -> {
            final long dx = x.diffMs < 0 ? Long.MAX_VALUE : x.diffMs;
            final long dy = y.diffMs < 0 ? Long.MAX_VALUE : y.diffMs;
            if (x.title != y.title) return x.title ? -1 : 1;
            return Long.compare(dx, dy);
        });
        return out;
    }

    private static String flat(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("\\(.*?\\)|\\[.*?\\]", " ")
                .replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    private static boolean similar(String a, String b) {
        final String x = flat(a), y = flat(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        if (x.contains(y) || y.contains(x)) return true;
        final String[] wa = words(a), wb = words(b);
        if (wa.length == 0 || wb.length == 0) return false;
        int hit = 0;
        for (String w : wa) for (String v : wb) if (w.equals(v)) { hit++; break; }
        return hit / (float) Math.max(wa.length, wb.length) >= 0.6f;
    }

    private static String[] words(String s) {
        final String t = s.toLowerCase(Locale.ROOT).replaceAll("\\(.*?\\)|\\[.*?\\]", " ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return t.isEmpty() ? new String[0] : t.split(" ");
    }

    private static String time(long ms) {
        final long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private static void showList(final Activity a, final Song song, List<Cand> list, String title,
                                 final Picked cb) {
        final float d = a.getResources().getDisplayMetrics().density;
        final int ink = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        final int soft = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFAAAAAA);
        final int good = MaterialColors.getColor(a, com.google.android.material.R.attr.colorPrimary, 0xFF80CBC4);
        final LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Math.round(8 * d), 0, Math.round(8 * d), 0);
        final ScrollView sv = new ScrollView(a);
        sv.addView(col);
        final AlertDialog[] dlg = new AlertDialog[1];
        final TypedValue tv = new TypedValue();
        a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        for (final Cand c : list) {
            final LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));
            row.setBackgroundResource(tv.resourceId);
            final TextView t1 = new TextView(a);
            t1.setText(c.t.title);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setTextColor(ink);
            t1.setMaxLines(2);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(t1);
            final TextView t2 = new TextView(a);
            final StringBuilder sb = new StringBuilder(c.t.artist);
            if (c.t.durationMs > 0) sb.append(" · ").append(time(c.t.durationMs));
            boolean exact = false;
            if (c.diffMs >= 0) {
                if (c.diffMs <= 1500) {
                    sb.append(" · same length");
                    exact = true;
                } else {
                    sb.append(" · ").append(c.diffMs / 1000).append(" s ")
                            .append(c.t.durationMs > song.durationMs ? "longer" : "shorter");
                }
            }
            t2.setText(sb.toString());
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t2.setTextColor(exact ? good : soft);
            row.addView(t2);
            row.setOnClickListener(v -> {
                if (dlg[0] != null) dlg[0].dismiss();
                YtLinks.set(a, song.id, c.t.videoId);
                cb.onPicked(c.t.videoId);
            });
            col.addView(row);
        }
        dlg[0] = new ThemedDialogBuilder(a)
                .setTitle(title)
                .setView(sv)
                .setNegativeButton("Cancel", null)
                .show();
    }
}
