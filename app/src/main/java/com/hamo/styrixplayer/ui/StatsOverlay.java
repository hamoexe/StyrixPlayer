package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.MotionEvent;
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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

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
        final int onAccent = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnPrimary, 0xFF000000);

        final FrameLayout page = new FrameLayout(a);
        page.setTag("stats_page");
        page.setBackgroundColor(bg);
        page.setClickable(true);
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        ViewCompat.setOnApplyWindowInsetsListener(page, (v, ins) -> {
            final Insets b = ins.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return ins;
        });
        page.post(() -> {
            ViewCompat.requestApplyInsets(page);
            final WindowInsetsCompat w = ViewCompat.getRootWindowInsets(page);
            if (w != null) {
                final Insets b = w.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
                page.setPadding(b.left, b.top, b.right, b.bottom);
            }
        });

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
        final TextView title = label(a, I18n.t("Listening stats"), 26, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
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
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setChipBackgroundColor(new android.content.res.ColorStateList(chk, new int[]{accent, variant}));
            c.setTextColor(new android.content.res.ColorStateList(chk, new int[]{onAccent, ink}));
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
                    fillBody(a, body, st, d, ink, soft, accent, variant, onAccent);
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

    private static LinearLayout card(Context c, float d) {
        final LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(R.drawable.bg_settings_card);
        l.setClipToOutline(true);
        final int p = Math.round(18 * d);
        l.setPadding(p, p, p, p);
        return l;
    }

    private static LinearLayout.LayoutParams gap(float d, int top) {
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Math.round(top * d);
        return lp;
    }

    private static void fillBody(Context c, LinearLayout body, Db.Stats st, float d, int ink, int soft,
                                 int accent, int variant, int onAccent) {
        if (st.totalMs == 0 && st.plays == 0) {
            final LinearLayout none = card(c, d);
            none.setGravity(Gravity.CENTER);
            final TextView t1 = label(c, I18n.t("Nothing here yet"), 18, ink);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            none.addView(t1);
            final TextView t2 = label(c, I18n.t("Play some music and come back."), 14, soft);
            t2.setPadding(0, Math.round(4 * d), 0, Math.round(12 * d));
            none.addView(t2);
            body.addView(none, gap(d, 12));
            return;
        }

        // hero: time listened + two numbers
        final LinearLayout hero = card(c, d);
        hero.addView(label(c, I18n.t("Time listened"), 13, soft));
        final TextView big = label(c, duration(st.totalMs), 44, accent);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(big);
        final LinearLayout nums = new LinearLayout(c);
        nums.setPadding(0, Math.round(10 * d), 0, 0);
        nums.addView(stat(c, String.valueOf(st.plays), I18n.t("plays"), ink, soft, d),
                new LinearLayout.LayoutParams(0, -2, 1f));
        nums.addView(stat(c, String.valueOf(st.songs), I18n.t("different songs"), ink, soft, d),
                new LinearLayout.LayoutParams(0, -2, 1f));
        hero.addView(nums);
        body.addView(hero, gap(d, 12));

        // chart
        final LinearLayout chart = card(c, d);
        final TextView ct = label(c, I18n.t("Last 14 days"), 15, ink);
        ct.setTypeface(Typeface.DEFAULT_BOLD);
        chart.addView(ct);
        final TextView hint = label(c, I18n.t("Tap a bar to see its time"), 12, soft);
        hint.setPadding(0, 0, 0, Math.round(6 * d));
        chart.addView(hint);
        chart.addView(new Bars(c, st.perDayMs, accent, variant, ink, soft, d),
                new LinearLayout.LayoutParams(-1, Math.round(150 * d)));
        body.addView(chart, gap(d, 14));

        // top lists with a switch
        final String[] names = {"Songs", "Artists", "Albums"};
        final ChipGroup tabs = new ChipGroup(c);
        tabs.setSingleSelection(true);
        tabs.setSelectionRequired(true);
        final int[][] chk = {{android.R.attr.state_checked}, {}};
        for (int i = 0; i < names.length; i++) {
            final Chip ch = new Chip(c);
            ch.setText(I18n.t(names[i]));
            ch.setCheckable(true);
            ch.setId(300 + i);
            ch.setCheckedIconVisible(false);
            ch.setChipStrokeWidth(0f);
            ch.setTypeface(Typeface.DEFAULT_BOLD);
            ch.setChipBackgroundColor(new ColorStateList(chk, new int[]{accent, variant}));
            ch.setTextColor(new ColorStateList(chk, new int[]{onAccent, ink}));
            tabs.addView(ch);
        }
        final TextView topTitle = label(c, I18n.t("Most played"), 18, ink);
        topTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topTitle.setPadding(0, Math.round(22 * d), 0, Math.round(4 * d));
        body.addView(topTitle);
        body.addView(tabs);
        final LinearLayout list = card(c, d);
        list.setPadding(Math.round(14 * d), Math.round(8 * d), Math.round(14 * d), Math.round(8 * d));
        body.addView(list, gap(d, 8));
        final Runnable[] show = new Runnable[1];
        final int[] tab = {0};
        show[0] = () -> {
            list.removeAllViews();
            final List<Db.Stat> rows = tab[0] == 0 ? st.topSongs : tab[0] == 1 ? st.topArtists : st.topAlbums;
            fillRows(c, list, rows, d, ink, soft, accent, variant, tab[0] == 0);
        };
        tabs.check(300);
        tabs.setOnCheckedStateChangeListener((g, ids) -> {
            if (ids.isEmpty()) return;
            tab[0] = ids.get(0) - 300;
            show[0].run();
        });
        show[0].run();
    }

    private static View stat(Context c, String value, String caption, int ink, int soft, float d) {
        final LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        final TextView v = label(c, value, 22, ink);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        l.addView(v);
        l.addView(label(c, caption, 13, soft));
        return l;
    }

    private static void fillRows(Context c, LinearLayout list, List<Db.Stat> rows, float d, int ink, int soft,
                                 int accent, int variant, boolean withArtist) {
        if (rows.isEmpty()) {
            final TextView t = label(c, I18n.t("Nothing here yet"), 14, soft);
            t.setPadding(Math.round(4 * d), Math.round(12 * d), 0, Math.round(12 * d));
            list.addView(t);
            return;
        }
        long max = 1;
        for (Db.Stat s : rows) max = Math.max(max, s.ms);
        int rank = 1;
        for (Db.Stat s : rows) {
            final LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Math.round(9 * d), 0, Math.round(9 * d));
            final TextView n = label(c, String.valueOf(rank++), 14, rank == 2 ? accent : soft);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            n.setGravity(Gravity.CENTER);
            row.addView(n, new LinearLayout.LayoutParams(Math.round(28 * d), -2));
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
            names.addView(new Meter(c, s.ms / (float) max, accent, variant, d),
                    new LinearLayout.LayoutParams(-1, Math.round(4 * d)));
            ((LinearLayout.LayoutParams) names.getChildAt(names.getChildCount() - 1).getLayoutParams())
                    .topMargin = Math.round(6 * d);
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
            final LinearLayout right = new LinearLayout(c);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            final TextView r1 = label(c, duration(s.ms), 14, ink);
            r1.setGravity(Gravity.END);
            right.addView(r1);
            final TextView r2 = label(c, s.plays + "×", 12, soft);
            r2.setGravity(Gravity.END);
            right.addView(r2);
            final LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
            rl.setMarginStart(Math.round(12 * d));
            row.addView(right, rl);
            list.addView(row);
        }
    }

    /** A thin bar showing a share of the top entry. */
    private static final class Meter extends View {
        private final float frac;
        private final int fill, track;
        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Meter(Context c, float frac, int fill, int track, float d) {
            super(c);
            this.frac = Math.max(0.04f, Math.min(1f, frac));
            this.fill = fill;
            this.track = track;
            this.d = d;
        }

        @Override
        protected void onDraw(Canvas cv) {
            final float h = getHeight(), w = getWidth();
            p.setColor(track);
            r.set(0, 0, w, h);
            cv.drawRoundRect(r, h / 2f, h / 2f, p);
            p.setColor(fill);
            r.set(0, 0, w * frac, h);
            cv.drawRoundRect(r, h / 2f, h / 2f, p);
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

    /** Listening time for each of the last 14 days. Tap a bar to see its time. */
    private static final class Bars extends View {
        private final long[] v;
        private final int accent, track, ink, soft;
        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int sel = -1;

        Bars(Context c, long[] v, int accent, int track, int ink, int soft, float d) {
            super(c);
            this.v = v;
            this.accent = accent;
            this.track = track;
            this.ink = ink;
            this.soft = soft;
            this.d = d;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                final int i = (int) (e.getX() / (getWidth() / (float) v.length));
                sel = (i == sel || i < 0 || i >= v.length) ? -1 : i;
                invalidate();
                performClick();
                return true;
            }
            return super.onTouchEvent(e);
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        @Override
        protected void onDraw(Canvas cv) {
            long max = 1;
            for (long x : v) max = Math.max(max, x);
            final int n = v.length;
            final float slot = getWidth() / (float) n;
            final float bw = slot * 0.62f;
            final float top = 22 * d, bottom = getHeight() - 20 * d;
            p.setTextSize(11 * d);
            p.setTextAlign(Paint.Align.CENTER);
            final Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, -(n - 1));
            final java.text.SimpleDateFormat dayName = new java.text.SimpleDateFormat("EEEEE", Locale.getDefault());
            for (int i = 0; i < n; i++) {
                final float cx = slot * i + slot / 2f;
                final float h = Math.max(4 * d, (bottom - top) * v[i] / (float) max);
                r.set(cx - bw / 2f, bottom - h, cx + bw / 2f, bottom);
                p.setTypeface(Typeface.DEFAULT);
                if (v[i] == 0) p.setColor(track);
                else p.setColor(i == n - 1 || i == sel ? accent : (accent & 0x00FFFFFF) | 0x99000000);
                cv.drawRoundRect(r, bw / 2f, bw / 2f, p);
                final boolean today = i == n - 1;
                p.setColor(today || i == sel ? ink : soft);
                p.setTypeface(today ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                cv.drawText(dayName.format(cal.getTime()), cx, getHeight() - 5 * d, p);
                if (i == sel) {
                    p.setColor(ink);
                    p.setTypeface(Typeface.DEFAULT_BOLD);
                    final String t = duration(v[i]);
                    final float half = p.measureText(t) / 2f;
                    final float x = Math.max(half, Math.min(getWidth() - half, cx));
                    cv.drawText(t, x, Math.max(14 * d, bottom - h - 6 * d), p);
                }
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
        }
    }
}
