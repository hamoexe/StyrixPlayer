package com.hamo.styrixplayer.ui;

import android.content.Context;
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

    private EqualizerDialog(Context ctx) {
        this.ctx = ctx;
        this.d = ctx.getResources().getDisplayMetrics().density;
    }

    static void show(Context ctx) {
        EqualizerDialog e = new EqualizerDialog(ctx);
        new ThemedDialogBuilder(ctx)
                .setView(e.build())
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
            bandValues.add(val);
        }

        // bass boost
        if (EqEngine.bassSupported()) {
            LinearLayout row = new LinearLayout(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, 0);
            row.addView(text("Bass boost", 13, soft), new LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT));
            bassSlider = new Slider(ctx);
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
        root.addView(reverbRow("Amount", ReverbProcessor.Settings.mix, ink, soft, v -> ReverbProcessor.Settings.mix = v));
        root.addView(reverbRow("Room size", ReverbProcessor.Settings.room, ink, soft, v -> ReverbProcessor.Settings.room = v));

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

    private View reverbRow(String label, float value, int ink, int soft, Apply apply) {
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(label, 13, soft), new LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT));
        Slider s = new Slider(ctx);
        s.setValueFrom(0);
        s.setValueTo(100);
        s.setValue(clamp(value * 100f, 0, 100));
        s.setLabelBehavior(LabelFormatter.LABEL_GONE);
        TextView val = text(Math.round(s.getValue()) + "%", 13, ink);
        val.setGravity(Gravity.END);
        s.addOnChangeListener((sl, v, fromUser) -> {
            val.setText(Math.round(v) + "%");
            if (!fromUser) return;
            apply.set(v / 100f);
            ReverbProcessor.Settings.save(ctx);
        });
        row.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(val, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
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
