package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;
import com.hamo.styrixplayer.playback.EqEngine;
import com.hamo.styrixplayer.playback.ReverbProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The equalizer (on/off, presets, one slider per band, bass boost) and the reverb. They apply to all music. */
final class EqualizerDialog {
    private final Context ctx;
    private final float d;
    private final List<Slider> bands = new ArrayList<>();
    private final List<TextView> bandValues = new ArrayList<>();
    private Slider bassSlider;
    private TextView bassValue;
    private ChipGroup presets;
    private boolean updating;
    private final List<Slider> sliders = new ArrayList<>();
    private final List<Chip> chips = new ArrayList<>();
    private MaterialSwitch master;

    private EqualizerDialog(Context ctx) {
        this.ctx = ctx;
        this.d = ctx.getResources().getDisplayMetrics().density;
    }

    static void show(Context ctx) {
        EqualizerDialog e = new EqualizerDialog(ctx);
        View content = e.build();
        e.paint();
        new ThemedDialogBuilder(ctx)
                .setView(content)
                .setPositiveButton("Done", null)
                .create()
                .show();
    }

    private int dp(int v) {
        return Math.round(v * d);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private View build() {
        final int ink = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        final int soft = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFAAAAAA);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(20), dp(24), dp(4));

        // title + switch
        LinearLayout head = new LinearLayout(ctx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Equalizer", 22, ink);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch on = new MaterialSwitch(ctx);
        on.setChecked(EqEngine.isOn(ctx));
        master = on;
        head.addView(on);
        root.addView(head);

        TextView note = text("Applies to all your music, local and online.", 13, soft);
        note.setPadding(0, dp(2), 0, dp(8));
        root.addView(note);
        if (!EqEngine.available()) {
            TextView n2 = text("Start a song once so the equalizer can attach. Changes are saved either way.", 13, soft);
            n2.setPadding(0, 0, 0, dp(8));
            root.addView(n2);
        }

        // presets
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        presets = new ChipGroup(ctx);
        presets.setSingleSelection(true);
        presets.setSelectionRequired(false);
        String current = EqEngine.preset(ctx);
        for (int i = 0; i < EqEngine.PRESET_NAMES.length; i++) {
            Chip c = new Chip(ctx);
            c.setText(EqEngine.PRESET_NAMES[i]);
            c.setCheckable(true);
            c.setId(View.generateViewId());
            c.setChecked(EqEngine.PRESET_NAMES[i].equals(current));
            chips.add(c);
            final int idx = i;
            c.setOnClickListener(v -> {
                EqEngine.usePreset(ctx, idx);
                refresh();
            });
            presets.addView(c);
        }
        presets.setSingleLine(true);
        hs.addView(presets);
        root.addView(hs);

        // bands
        final int min = EqEngine.minLevel(), max = EqEngine.maxLevel();
        for (int b = 0; b < EqEngine.bandCount(); b++) {
            final int band = b;
            LinearLayout row = new LinearLayout(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView hz = text(hzLabel(EqEngine.bandHz(b)), 13, soft);
            row.addView(hz, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
            Slider s = new Slider(ctx);
            s.setValueFrom(min / 100f);
            s.setValueTo(max / 100f);
            s.setValue(clamp(EqEngine.level(ctx, b) / 100f, min / 100f, max / 100f));
            s.setLabelBehavior(LabelFormatter.LABEL_GONE);
            TextView val = text(dbLabel(s.getValue()), 13, ink);
            val.setGravity(Gravity.END);
            s.addOnChangeListener((sl, v, fromUser) -> {
                val.setText(dbLabel(v));
                if (!fromUser || updating) return;
                EqEngine.setLevel(ctx, band, Math.round(v * 100f));
                presets.clearCheck();
            });
            row.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(val, new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(row);
            bands.add(s);
            sliders.add(s);
            bandValues.add(val);
        }

        // bass boost
        if (EqEngine.bassSupported()) {
            LinearLayout row = new LinearLayout(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, 0);
            row.addView(text("Bass boost", 13, soft), new LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT));
            bassSlider = new Slider(ctx);
            sliders.add(bassSlider);
            bassSlider.setValueFrom(0);
            bassSlider.setValueTo(100);
            bassSlider.setValue(clamp(EqEngine.bassStrength(ctx) / 10f, 0, 100));
            bassSlider.setLabelBehavior(LabelFormatter.LABEL_GONE);
            bassValue = text(Math.round(bassSlider.getValue()) + "%", 13, ink);
            bassValue.setGravity(Gravity.END);
            bassSlider.addOnChangeListener((sl, v, fromUser) -> {
                bassValue.setText(Math.round(v) + "%");
                if (fromUser && !updating) EqEngine.setBass(ctx, Math.round(v * 10f));
            });
            row.addView(bassSlider, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(bassValue, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(row);
        }

        // reverb (its own part of the player's audio, independent of the switch above; 0 = off)
        TextView rvTitle = text("Reverb", 18, ink);
        rvTitle.setPadding(0, dp(18), 0, 0);
        root.addView(rvTitle);
        root.addView(reverbRow("Wet", 0, 100, ReverbProcessor.Settings.mix * 100f, "%", ink, soft, v -> ReverbProcessor.Settings.mix = v / 100f));
        root.addView(reverbRow("Stereo width", 0, 100, ReverbProcessor.Settings.width * 100f, "%", ink, soft, v -> ReverbProcessor.Settings.width = v / 100f));
        root.addView(reverbRow("High freq damping", 0, 100, ReverbProcessor.Settings.damping * 100f, "%", ink, soft, v -> ReverbProcessor.Settings.damping = v / 100f));
        root.addView(reverbRow("Room size", 0, 100, ReverbProcessor.Settings.room * 100f, "%", ink, soft, v -> ReverbProcessor.Settings.room = v / 100f));
        root.addView(reverbRow("Pre-delay", 0, 250, ReverbProcessor.Settings.preDelayMs, " ms", ink, soft, v -> ReverbProcessor.Settings.preDelayMs = v));
        root.addView(reverbRow("Low freq cut", 20, 1000, ReverbProcessor.Settings.lowCutHz, " Hz", ink, soft, v -> ReverbProcessor.Settings.lowCutHz = v));

        on.setOnCheckedChangeListener((b, checked) -> {
            EqEngine.setOn(ctx, checked);
            setEnabledAll(checked);
        });
        setEnabledAll(on.isChecked());

        ScrollView sv = new ScrollView(ctx);
        sv.addView(root);
        return sv;
    }

    private interface Apply {
        void set(float v);
    }

    /** A labelled slider on its own line, the value on the right (like a studio reverb). */
    private View reverbRow(String label, float from, float to, float value, String unit, int ink, int soft, Apply apply) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(ctx);
        top.setPadding(0, dp(6), 0, 0);
        top.addView(text(label, 14, ink), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Slider s = new Slider(ctx);
        sliders.add(s);
        s.setValueFrom(from);
        s.setValueTo(to);
        s.setValue(clamp(value, from, to));
        s.setLabelBehavior(LabelFormatter.LABEL_GONE);
        TextView val = text(Math.round(s.getValue()) + unit, 14, soft);
        val.setGravity(Gravity.END);
        top.addView(val);
        s.addOnChangeListener((sl, v, fromUser) -> {
            val.setText(Math.round(v) + unit);
            if (!fromUser) return;
            apply.set(v);
            ReverbProcessor.Settings.save(ctx);
        });
        box.addView(top);
        box.addView(s);
        return box;
    }

    private static ColorStateList csl(int color) {
        return ColorStateList.valueOf(color);
    }

    private static int withAlpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** Colors everything from the live cover palette (or the app's colors when there is none). */
    private void paint() {
        final AmbientTheme.Palette p = AmbientTheme.active(ctx) ? AmbientTheme.current() : null;
        final int accent, onAccent, variant, container, onContainer, text;
        if (p != null) {
            accent = p.accent;
            onAccent = p.onAccent;
            variant = p.variant;
            container = p.accentContainer;
            onContainer = p.onAccentContainer;
            text = p.text;
        } else {
            accent = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorPrimary, 0xFF80CBC4);
            onAccent = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnPrimary, 0xFF003731);
            variant = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceVariant, 0xFF444444);
            container = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSecondaryContainer, 0xFF334F4B);
            onContainer = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFFFFFFFF);
            text = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF);
        }
        final int[][] states = {{android.R.attr.state_enabled}, {}};
        for (Slider s : sliders) {
            s.setThumbTintList(new ColorStateList(states, new int[]{accent, withAlpha(text, 0x55)}));
            s.setTrackActiveTintList(new ColorStateList(states, new int[]{accent, withAlpha(text, 0x30)}));
            s.setTrackInactiveTintList(new ColorStateList(states, new int[]{variant, withAlpha(variant, 0x60)}));
            s.setHaloTintList(csl(withAlpha(accent, 0x33)));
        }
        if (master != null) {
            final int[][] chk = {{android.R.attr.state_checked}, {}};
            master.setThumbTintList(new ColorStateList(chk, new int[]{onAccent, withAlpha(text, 0xB0)}));
            master.setTrackTintList(new ColorStateList(chk, new int[]{accent, variant}));
            master.setTrackDecorationTintList(new ColorStateList(chk, new int[]{accent, withAlpha(text, 0x70)}));
        }
        final int[][] chk = {{android.R.attr.state_checked}, {}};
        for (Chip c : chips) {
            c.setChipBackgroundColor(new ColorStateList(chk, new int[]{container, variant}));
            c.setTextColor(new ColorStateList(chk, new int[]{onContainer, text}));
            c.setChipStrokeWidth(0f);
            c.setCheckedIconVisible(false);
            c.setRippleColor(csl(withAlpha(accent, 0x33)));
        }
    }

    private void setEnabledAll(boolean on) {
        for (Slider s : bands) s.setEnabled(on);
        if (bassSlider != null) bassSlider.setEnabled(on);
        for (int i = 0; i < presets.getChildCount(); i++) presets.getChildAt(i).setEnabled(on);
    }

    /** After a preset: move every slider to the saved values. */
    private void refresh() {
        updating = true;
        final int min = EqEngine.minLevel(), max = EqEngine.maxLevel();
        for (int b = 0; b < bands.size(); b++) {
            bands.get(b).setValue(clamp(EqEngine.level(ctx, b) / 100f, min / 100f, max / 100f));
        }
        if (bassSlider != null) bassSlider.setValue(clamp(EqEngine.bassStrength(ctx) / 10f, 0, 100));
        updating = false;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String hzLabel(int hz) {
        if (hz < 1000) return hz + " Hz";
        if (hz % 1000 == 0) return (hz / 1000) + " kHz";
        return String.format(Locale.US, "%.1f kHz", hz / 1000f);
    }

    private static String dbLabel(float db) {
        return String.format(Locale.US, "%+.1f dB", db);
    }
}
