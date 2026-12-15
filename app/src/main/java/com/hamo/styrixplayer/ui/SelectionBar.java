package com.hamo.styrixplayer.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.hamo.styrixplayer.R;

/** The bar on top of the screen while songs are being picked: close, how many, select all, more. */
final class SelectionBar {
    private final Activity a;
    private final LinearLayout bar;
    private final TextView count;
    private boolean shown;

    SelectionBar(Activity a, FrameLayout root, Runnable onClose, Runnable onAll, View.OnClickListener onMore) {
        this.a = a;
        final float d = a.getResources().getDisplayMetrics().density;
        bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        final int fill = MaterialColors.getColor(root,
                com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY);
        final int fg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        final int accent = MaterialColors.getColor(root, com.google.android.material.R.attr.colorPrimary, fg);
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(28 * d);
        bar.setBackground(bg);
        bar.setElevation(8 * d);
        bar.setPadding((int) (4 * d), 0, (int) (4 * d), 0);

        final TypedValue ripple = new TypedValue();
        a.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);

        final ImageButton close = new ImageButton(a);
        close.setImageResource(R.drawable.ic_close);
        close.setImageTintList(android.content.res.ColorStateList.valueOf(fg));
        close.setBackgroundResource(ripple.resourceId);
        close.setContentDescription("Cancel selection");
        close.setOnClickListener(v -> onClose.run());
        bar.addView(close, new LinearLayout.LayoutParams((int) (48 * d), (int) (56 * d)));

        count = new TextView(a);
        count.setTextColor(fg);
        count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        count.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        bar.addView(count, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final TextView all = new TextView(a);
        all.setText("All");
        all.setTextColor(accent);
        all.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        all.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        all.setGravity(Gravity.CENTER);
        all.setBackgroundResource(ripple.resourceId);
        all.setPadding((int) (14 * d), 0, (int) (14 * d), 0);
        all.setOnClickListener(v -> onAll.run());
        bar.addView(all, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (int) (56 * d)));

        final ImageButton more = new ImageButton(a);
        more.setImageResource(R.drawable.ic_more_vert);
        more.setImageTintList(android.content.res.ColorStateList.valueOf(fg));
        more.setBackgroundResource(ripple.resourceId);
        more.setContentDescription("Actions");
        more.setOnClickListener(onMore);
        more.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) ThemedPopupMenu.rememberTouch(ev);
            return false;
        });
        bar.addView(more, new LinearLayout.LayoutParams((int) (48 * d), (int) (56 * d)));

        int status = 0;
        final int rid = a.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (rid > 0) status = a.getResources().getDimensionPixelSize(rid);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        lp.setMargins((int) (12 * d), status + (int) (8 * d), (int) (12 * d), 0);
        bar.setVisibility(View.GONE);
        root.addView(bar, lp);
    }

    void setCount(int n) {
        count.setText(n + (n == 1 ? " song selected" : " songs selected"));
    }

    void show() {
        if (shown) return;
        shown = true;
        final float d = a.getResources().getDisplayMetrics().density;
        bar.animate().cancel();
        bar.setAlpha(0f);
        bar.setTranslationY(-16 * d);
        bar.setVisibility(View.VISIBLE);
        bar.animate().alpha(1f).translationY(0f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    void hide() {
        if (!shown) return;
        shown = false;
        final float d = a.getResources().getDisplayMetrics().density;
        bar.animate().cancel();
        bar.animate().alpha(0f).translationY(-16 * d).setDuration(200)
                .withEndAction(() -> {
                    if (!shown) bar.setVisibility(View.GONE);
                }).start();
    }
}
