package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.data.Db;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Your listening history: time listened, plays, your top songs, artists and albums, and a bar chart
 * of the last two weeks. A full-screen page over the current screen; back closes it.
 */
public final class StatsOverlay {

    private static final int[] PERIOD_DAYS = {7, 30, 365, 0};      // 0 = all time
    private static final String[] PERIOD_NAMES = {"Week", "Month", "Year", "All time"};

    private StatsOverlay() {}

    public static void show(final AppCompatActivity a) {
        final ViewGroup content = a.findViewById(android.R.id.content);
        final int tag = 0x5747;
        if (content.findViewWithTag("stats_page") != null) return;
        final float d = a.getResources().getDisplayMetrics().density;
        final int ink = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        final int soft = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFAAAAAA);
        final int accent = MaterialColors.getColor(a, com.google.android.material.R.attr.colorPrimary, 0xFF80CBC4);
        final int bg = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurface, 0xFF111111);
        final int container = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSecondaryContainer, 0xFF334F4B);
        final int onContainer = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFFFFFFFF);
        final int variant = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceVariant, 0xFF333333);

        final FrameLayout page = new FrameLayout(a);
        page.setTag("stats_page");
        page.setBackgroundColor(bg);
        page.setClickable(true);
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        BaseActivity.padSystemBars(page, true, true);

        final LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        final ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(col);
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        // header
        final LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Math.round(8 * d), Math.round(8 * d), Math.round(16 * d), Math.round(4 * d));
        final ImageButton back = new ImageButton(a);
        back.setImageResource(R.drawable.ic_arrow_back);
        back.setColorFilter(ink);
        back.setBackgroundResource(android.R.color.transparent);
        back.setRotation(0f);
        back.setPadding(Math.round(12 * d), Math.round(12 * d), Math.round(12 * d), Math.round(12 * d));
        head.addView(back, new LinearLayout.LayoutParams(Math.round(48 * d), Math.round(48 * d)));
        head.addView(label(a, I18n.t("Listening stats"), 24, ink), new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(head);

        // period chips
        final ChipGroup chips = new ChipGroup(a);
        chips.setSingleSelection(true);
        chips.setSelectionRequired(true);
        chips.setPadding(Math.round(16 * d), Math.round(4 * d), Math.round(16 * d), 0);
        final int[][] chk = {{android.R.attr.state_checked}, {}};
        for (int i = 0; i < PERIOD_NAMES.length; i++) {
            final Chip c = new Chip(a);
            c.setText(I18n.t(PERIOD_NAMES[i]));
            c.setCheckable(true);
            c.setId(100 + i);
            c.setCheckedIconVisible(false);
            c.setChipStrokeWidth(0f);
            c.setChipBackgroundColor(new android.content.res.ColorStateList(chk, new int[]{container, variant}));
            c.setTextColor(new android.content.res.ColorStateList(chk, new int[]{onContainer, ink}));
            chips.addView(c);
        }
        col.addView(chips);

        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Math.round(20 * d), Math.round(8 * d), Math.round(20 * d), Math.round(32 * d));
        col.addView(body);

        final int[] period = {1};
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            final int days = PERIOD_DAYS[period[0]];
            final long since = days == 0 ? 0 : System.currentTimeMillis() - days * 86_400_000L;
            new Thread(() -> {
                final Db.Stats st = Db.get(a).stats(since);
                a.runOnUiThread(() -> {
                    if (a.isDestroyed()) return;
                    body.removeAllViews();
                    fillBody(a, body, st, d, ink, soft, accent, variant);
                });
            }).start();
        };
        chips.check(100 + period[0]);
        chips.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            period[0] = ids.get(0) - 100;
            fill[0].run();
        });
        fill[0].run();

        page.setAlpha(0f);
        page.animate().alpha(1f).setDuration(220).start();
        final OnBackPressedCallback[] cb = new OnBackPressedCallback[1];
        final Runnable close = () -> {
            cb[0].remove();
            page.animate().alpha(0f).setDuration(180).withEndAction(() -> content.removeView(page)).start();
        };
        cb[0] = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                close.run();
            }
        };
        a.getOnBackPressedDispatcher().addCallback(a, cb[0]);
        back.setOnClickListener(v -> close.run());
    }

    private static void fillBody(Context c, LinearLayout body, Db.Stats st, float d, int ink, int soft,
                                 int accent, int variant) {
        if (st.totalMs == 0 && st.plays == 0) {
            final TextView none = label(c, I18n.t("Nothing here yet. Play some music and come back."), 15, soft);
            none.setPadding(0, Math.round(32 * d), 0, 0);
            body.addView(none);
            return;
        }
        final TextView big = label(c, duration(st.totalMs), 40, ink);
        big.setPadding(0, Math.round(8 * d), 0, 0);
        body.addView(big);
        body.addView(label(c, st.plays + " " + I18n.t("plays") + " · " + st.songs + " " + I18n.t("different songs"),
                14, soft));

        final TextView chartTitle = label(c, I18n.t("Last 14 days"), 15, ink);
        chartTitle.setPadding(0, Math.round(20 * d), 0, Math.round(6 * d));
        body.addView(chartTitle);
        body.addView(new Bars(c, st.perDayMs, accent, variant, soft, d),
                new LinearLayout.LayoutParams(-1, Math.round(120 * d)));

        section(c, body, "Top songs", st.topSongs, d, ink, soft, true);
        section(c, body, "Top artists", st.topArtists, d, ink, soft, false);
        section(c, body, "Top albums", st.topAlbums, d, ink, soft, false);
    }

    private static void section(Context c, LinearLayout body, String title, List<Db.Stat> rows, float d,
                                int ink, int soft, boolean withArtist) {
        if (rows.isEmpty()) return;
        final TextView t = label(c, I18n.t(title), 18, ink);
        t.setPadding(0, Math.round(24 * d), 0, Math.round(4 * d));
        body.addView(t);
        int rank = 1;
        for (Db.Stat s : rows) {
            final LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Math.round(8 * d), 0, Math.round(8 * d));
            final TextView n = label(c, String.valueOf(rank++), 15, soft);
            n.setGravity(Gravity.CENTER);
            row.addView(n, new LinearLayout.LayoutParams(Math.round(30 * d), -2));
            final LinearLayout names = new LinearLayout(c);
            names.setOrientation(LinearLayout.VERTICAL);
            final TextView title1 = label(c, s.title.isEmpty() ? I18n.t("Unknown") : s.title, 15, ink);
            title1.setSingleLine(true);
            title1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            names.addView(title1);
            final String sub = withArtist && !s.subtitle.isEmpty() ? s.subtitle : "";
            if (!sub.isEmpty()) {
                final TextView st = label(c, sub, 13, soft);
                st.setSingleLine(true);
                st.setEllipsize(android.text.TextUtils.TruncateAt.END);
                names.addView(st);
            }
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView right = label(c, s.plays + "× · " + duration(s.ms), 13, soft);
            right.setGravity(Gravity.END);
            row.addView(right, new LinearLayout.LayoutParams(-2, -2));
            body.addView(row);
        }
    }

    private static TextView label(Context c, String text, float sp, int color) {
        final TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static String duration(long ms) {
        final long min = ms / 60_000L;
        if (min < 1) return Math.max(0, ms / 1000) + " s";
        if (min < 60) return min + " min";
        final long h = min / 60;
        if (h < 100) return h + " h " + (min % 60) + " min";
        return h + " h";
    }

    /** Listening time for each of the last 14 days. */
    private static final class Bars extends View {
        private final long[] v;
        private final int accent, track, soft;
        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Bars(Context c, long[] v, int accent, int track, int soft, float d) {
            super(c);
            this.v = v;
            this.accent = accent;
            this.track = track;
            this.soft = soft;
            this.d = d;
        }

        @Override
        protected void onDraw(Canvas cv) {
            long max = 1;
            for (long x : v) max = Math.max(max, x);
            final int n = v.length;
            final float slot = getWidth() / (float) n;
            final float bw = slot * 0.62f;
            final float top = 4 * d, bottom = getHeight() - 18 * d;
            p.setTextSize(10 * d);
            p.setTextAlign(Paint.Align.CENTER);
            final Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, -(n - 1));
            for (int i = 0; i < n; i++) {
                final float cx = slot * i + slot / 2f;
                final float h = Math.max(3 * d, (bottom - top) * v[i] / (float) max);
                r.set(cx - bw / 2f, bottom - h, cx + bw / 2f, bottom);
                p.setColor(v[i] == 0 ? track : accent);
                cv.drawRoundRect(r, 4 * d, 4 * d, p);
                if (i % 2 == (n - 1) % 2) {
                    p.setColor(soft);
                    cv.drawText(String.format(Locale.US, "%d", cal.get(Calendar.DAY_OF_MONTH)), cx,
                            getHeight() - 4 * d, p);
                }
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
        }
    }
}
