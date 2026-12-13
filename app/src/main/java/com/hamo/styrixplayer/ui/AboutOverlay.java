package com.hamo.styrixplayer.ui;

import android.animation.ObjectAnimator;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.hamo.styrixplayer.AppInfo;
import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.R;
import com.hamo.styrixplayer.update.Updater;

/**
 * The About page: the app's icon, big, with its rings turning, a few words about the app and where
 * to find the maker. It is a full-screen page laid over the current screen (no extra activity), and
 * the back button or gesture closes it.
 */
public final class AboutOverlay {

    private AboutOverlay() {}

    public static void show(final AppCompatActivity a) {
        final ViewGroup content = a.findViewById(android.R.id.content);
        if (content.findViewById(R.id.about_root) != null) return;
        final View page = LayoutInflater.from(a).inflate(R.layout.activity_about, content, false);
        content.addView(page);
        BaseActivity.padSystemBars(page, true, true);

        ((TextView) page.findViewById(R.id.about_version)).setText(I18n.t("Version") + " " + AppInfo.VERSION_NAME
                + " (" + I18n.t("build") + " " + AppInfo.VERSION_CODE + ")");
        ((TextView) page.findViewById(R.id.about_blurb)).setText(I18n.t(
                "A music player with synced lyrics, YouTube Music, a parametric equalizer with reverb, Android Auto and a visualizer. "
                        + "Made by Hamo (STYR1X), one release at a time."));

        final LinearLayout links = page.findViewById(R.id.about_links);
        row(a, links, R.drawable.ic_person, "GitHub", AppInfo.GITHUB_URL.replace("https://", ""),
                v -> open(a, AppInfo.GITHUB_URL));
        row(a, links, R.drawable.ic_code, I18n.t("Source and releases"), "github.com/" + Updater.REPO,
                v -> open(a, "https://github.com/" + Updater.REPO));
        row(a, links, R.drawable.ic_send, "Telegram", AppInfo.TELEGRAM_URL.replace("https://", ""),
                v -> open(a, AppInfo.TELEGRAM_URL));
        row(a, links, R.drawable.ic_lyrics, "Styrics", I18n.t("The lyrics library behind the synced lyrics"),
                v -> open(a, AppInfo.STYRICS_URL));
        final com.google.android.material.button.MaterialButton upd = page.findViewById(R.id.about_update);
        upd.setText(I18n.t("Check for updates"));
        upd.setOnClickListener(v -> Updater.check(a, true));

        // the badge grows in; the two rings turn slowly in opposite directions; the note breathes
        final View hero = page.findViewById(R.id.about_hero);
        hero.setScaleX(0.8f);
        hero.setScaleY(0.8f);
        hero.setAlpha(0f);
        hero.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        final ObjectAnimator outer = spin(page.findViewById(R.id.about_ring_outer), 360f, 28_000);
        final ObjectAnimator inner = spin(page.findViewById(R.id.about_ring_inner), -360f, 19_000);
        final View note = page.findViewById(R.id.about_note);
        final ObjectAnimator pulse = ObjectAnimator.ofFloat(note, View.SCALE_X, 1f, 1.05f);
        pulse.setDuration(2400);
        pulse.setRepeatCount(ObjectAnimator.INFINITE);
        pulse.setRepeatMode(ObjectAnimator.REVERSE);
        pulse.setInterpolator(new AccelerateDecelerateInterpolator());
        pulse.addUpdateListener(an -> note.setScaleY((float) an.getAnimatedValue()));
        pulse.start();

        page.setAlpha(0f);
        page.animate().alpha(1f).setDuration(220).start();

        final OnBackPressedCallback[] cb = new OnBackPressedCallback[1];
        final Runnable close = () -> {
            cb[0].remove();
            page.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                outer.cancel();
                inner.cancel();
                pulse.cancel();
                content.removeView(page);
            }).start();
        };
        cb[0] = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() { close.run(); }
        };
        a.getOnBackPressedDispatcher().addCallback(a, cb[0]);
        page.findViewById(R.id.about_back).setOnClickListener(v -> close.run());
    }

    private static ObjectAnimator spin(View v, float degrees, long ms) {
        final ObjectAnimator an = ObjectAnimator.ofFloat(v, View.ROTATION, 0f, degrees);
        an.setDuration(ms);
        an.setRepeatCount(ObjectAnimator.INFINITE);
        an.setInterpolator(new LinearInterpolator());
        an.start();
        return an;
    }

    private static void row(AppCompatActivity a, LinearLayout into, int icon, String title, String summary,
                            View.OnClickListener click) {
        final float d = a.getResources().getDisplayMetrics().density;
        final View row = LayoutInflater.from(a).inflate(R.layout.row_setting, into, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        ((TextView) row.findViewById(R.id.row_summary)).setText(summary);
        row.setOnClickListener(click);
        final LinearLayout wrap = (LinearLayout) row;
        // icon in front, chevron at the end
        final android.widget.ImageView ic = new android.widget.ImageView(a);
        ic.setBackgroundResource(R.drawable.bg_section_icon);
        ic.setImageResource(icon);
        ic.setImageTintList(android.content.res.ColorStateList.valueOf(com.google.android.material.color.MaterialColors
                .getColor(ic, com.google.android.material.R.attr.colorOnPrimaryContainer)));
        final int ip = Math.round(9 * d);
        ic.setPadding(ip, ip, ip, ip);
        final LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d));
        il.setMarginEnd(Math.round(14 * d));
        wrap.addView(ic, 0, il);
        final android.widget.ImageView ch = new android.widget.ImageView(a);
        ch.setImageResource(R.drawable.ic_chevron_right);
        ch.setImageTintList(android.content.res.ColorStateList.valueOf(com.google.android.material.color.MaterialColors
                .getColor(ch, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        wrap.addView(ch, new LinearLayout.LayoutParams(Math.round(24 * d), Math.round(24 * d)));
        into.addView(row);
    }

    private static void open(AppCompatActivity a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(a, I18n.t("No app can open this link"), Toast.LENGTH_SHORT).show();
        }
    }
}
