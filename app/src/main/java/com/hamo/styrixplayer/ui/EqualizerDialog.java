package com.hamo.styrixplayer.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;
import com.hamo.styrixplayer.I18n;
import com.hamo.styrixplayer.playback.EqEngine;
import com.hamo.styrixplayer.playback.ParamEq;
import com.hamo.styrixplayer.playback.ReverbProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The equalizer (on/off, presets, one slider per band, bass boost) and the reverb. They apply to all music. */
final class EqualizerDialog {
    private final Context ctx;
    private final float d;
    private Slider bassSlider;
    private TextView bassValue;
    private ChipGroup presets;
    private boolean updating;
    private final List<Slider> sliders = new ArrayList<>();
    private final List<Chip> chips = new ArrayList<>();
    private MaterialSwitch master;
    private EqCurveView curve;
    private Slider gainS, freqS, qS, preS;
    private TextView bandTitle, gainV, freqV, qV, preV, profileNote, deviceNote;
    private View deleteBtn;
    private LinearLayout bandBox, deviceBox;
    private int sel = 4;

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

        // graph
        curve = new EqCurveView(ctx);
        curve.setProfile(ParamEq.work(ctx));
        curve.setSelected(sel);
        curve.setListener(new EqCurveView.Listener() {
            @Override public void onSelected(int band) {
                sel = band;
                syncBand();
            }

            @Override public void onChanged(int band) {
                ParamEq.edited(ctx);
                syncBand();
                profileLabel();
            }
        });
        root.addView(curve, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        com.google.android.material.checkbox.MaterialCheckBox free =
                new com.google.android.material.checkbox.MaterialCheckBox(ctx);
        free.setText(I18n.t("Move frequency too (drag sideways)"));
        free.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        free.setTextColor(soft);
        free.setOnCheckedChangeListener((v, c) -> curve.setFreeFreq(c));
        root.addView(free);

        // the band you picked
        bandBox = new LinearLayout(ctx);
        bandBox.setOrientation(LinearLayout.VERTICAL);
        bandTitle = text("", 15, ink);
        bandBox.addView(bandTitle);
        gainV = text("", 13, ink);
        freqV = text("", 13, ink);
        qV = text("", 13, ink);
        gainS = bandSlider(bandBox, "Gain", -ParamEq.MAX_DB, ParamEq.MAX_DB, gainV, soft);
        freqS = bandSlider(bandBox, "Frequency", 0f, 1000f, freqV, soft);
        qS = bandSlider(bandBox, "Width (Q)", 0f, 1000f, qV, soft);
        gainS.setStepSize(0.5f);
        gainS.addOnChangeListener((sl, v, user) -> {
            if (!user || updating) return;
            ParamEq.work(ctx).db[sel] = v;
            bandEdited();
        });
        freqS.addOnChangeListener((sl, v, user) -> {
            if (!user || updating) return;
            ParamEq.work(ctx).hz[sel] = sliderToHz(v);
            bandEdited();
        });
        qS.addOnChangeListener((sl, v, user) -> {
            if (!user || updating) return;
            ParamEq.work(ctx).q[sel] = sliderToQ(v);
            bandEdited();
        });
        root.addView(bandBox);

        // preamp
        LinearLayout preRow = new LinearLayout(ctx);
        preRow.setGravity(Gravity.CENTER_VERTICAL);
        preRow.addView(text(I18n.t("Preamp"), 13, soft), new LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.WRAP_CONTENT));
        preS = new Slider(ctx);
        sliders.add(preS);
        preS.setValueFrom(-12f);
        preS.setValueTo(6f);
        preS.setStepSize(0.5f);
        preS.setValue(clamp(ParamEq.work(ctx).pre, -12f, 6f));
        preS.setLabelBehavior(LabelFormatter.LABEL_GONE);
        preV = text(dbLabel(preS.getValue()), 13, ink);
        preV.setGravity(Gravity.END);
        preS.addOnChangeListener((sl, v, user) -> {
            preV.setText(dbLabel(v));
            if (!user || updating) return;
            ParamEq.work(ctx).pre = v;
            ParamEq.edited(ctx);
            profileLabel();
        });
        preRow.addView(preS, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        preRow.addView(preV, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(preRow);

        // profiles
        profileNote = text("", 13, soft);
        profileNote.setPadding(0, dp(10), 0, dp(2));
        root.addView(profileNote);
        HorizontalScrollView hs = new HorizontalScrollView(ctx);
        hs.setHorizontalScrollBarEnabled(false);
        presets = new ChipGroup(ctx);
        presets.setSingleSelection(true);
        presets.setSelectionRequired(false);
        presets.setSingleLine(true);
        hs.addView(presets);
        root.addView(hs);
        LinearLayout acts = new LinearLayout(ctx);
        acts.addView(textButton("Save as…", v -> askName()));
        deleteBtn = textButton("Delete", v -> {
            ParamEq.delete(ctx, ParamEq.curName(ctx));
            refresh();
        });
        acts.addView(deleteBtn);
        acts.addView(textButton("Reset", v -> {
            ParamEq.use(ctx, "Flat");
            refresh();
        }));
        root.addView(acts);

        // per output device
        deviceBox = new LinearLayout(ctx);
        deviceBox.setOrientation(LinearLayout.VERTICAL);
        deviceBox.setPadding(0, dp(6), 0, 0);
        deviceNote = text("", 13, soft);
        deviceBox.addView(deviceNote);
        MaterialSwitch auto = new MaterialSwitch(ctx);
        auto.setText(I18n.t("Switch profile by output"));
        auto.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        auto.setTextColor(ink);
        auto.setChecked(ParamEq.autoSwitch(ctx));
        auto.setOnCheckedChangeListener((v, c) -> {
            ParamEq.setAutoSwitch(ctx, c);
            refresh();
        });
        deviceBox.addView(auto);
        LinearLayout devActs = new LinearLayout(ctx);
        devActs.addView(textButton("Use this profile for this output", v -> {
            ParamEq.remember(ctx, ParamEq.deviceKey(ctx), ParamEq.curName(ctx));
            refresh();
        }));
        devActs.addView(textButton("Forget", v -> {
            ParamEq.forget(ctx, ParamEq.deviceKey(ctx));
            refresh();
        }));
        deviceBox.addView(devActs);
        root.addView(deviceBox);

        rebuildChips();
        syncBand();
        profileLabel();
        refreshDevice();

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
            ParamEq.setOn(ctx, checked);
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
        if (curve != null) curve.setColors(accent, withAlpha(text, 0x30), text);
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
        curve.setEnabled(on);
        curve.setAlpha(on ? 1f : 0.4f);
        // the reverb sliders are separate from the switch and stay usable
        for (Slider s : new Slider[]{gainS, freqS, qS, preS, bassSlider}) if (s != null) s.setEnabled(on);
        for (int i = 0; i < presets.getChildCount(); i++) presets.getChildAt(i).setEnabled(on);
    }

    private TextView textButton(String label, View.OnClickListener l) {
        TextView t = text(I18n.t(label), 14, MaterialColors.getColor(ctx,
                com.google.android.material.R.attr.colorPrimary, 0xFF80CBC4));
        t.setPadding(0, dp(10), dp(18), dp(10));
        t.setOnClickListener(l);
        return t;
    }

    /** A labelled slider on its own line inside the selected-band box. */
    private Slider bandSlider(LinearLayout box, String label, float from, float to, TextView val, int soft) {
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(I18n.t(label), 13, soft), new LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.WRAP_CONTENT));
        Slider s = new Slider(ctx);
        sliders.add(s);
        s.setValueFrom(from);
        s.setValueTo(to);
        s.setValue(from);
        s.setLabelBehavior(LabelFormatter.LABEL_GONE);
        val.setGravity(Gravity.END);
        row.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(val, new LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(row);
        return s;
    }

    // frequency and width sliders are logarithmic: 0..1000 maps onto 20 Hz..20 kHz and Q 0.3..8
    private static float sliderToHz(float v) {
        return (float) Math.exp(Math.log(20.0) + v / 1000.0 * (Math.log(20000.0) - Math.log(20.0)));
    }

    private static float hzToSlider(float hz) {
        return (float) ((Math.log(hz) - Math.log(20.0)) / (Math.log(20000.0) - Math.log(20.0)) * 1000.0);
    }

    private static float sliderToQ(float v) {
        return (float) Math.exp(Math.log(0.3) + v / 1000.0 * (Math.log(8.0) - Math.log(0.3)));
    }

    private static float qToSlider(float q) {
        return (float) ((Math.log(q) - Math.log(0.3)) / (Math.log(8.0) - Math.log(0.3)) * 1000.0);
    }

    private void bandEdited() {
        ParamEq.edited(ctx);
        curve.invalidate();
        syncBand();
        profileLabel();
    }

    /** Shows the selected band's numbers. */
    private void syncBand() {
        final ParamEq.Profile pr = ParamEq.work(ctx);
        updating = true;
        bandTitle.setText(I18n.t("Band") + " " + (sel + 1) + " · " + hzLabel(Math.round(pr.hz[sel])));
        gainS.setValue(clamp(pr.db[sel], -ParamEq.MAX_DB, ParamEq.MAX_DB));
        freqS.setValue(clamp(hzToSlider(pr.hz[sel]), 0f, 1000f));
        qS.setValue(clamp(qToSlider(pr.q[sel]), 0f, 1000f));
        gainV.setText(dbLabel(pr.db[sel]));
        freqV.setText(hzLabel(Math.round(pr.hz[sel])));
        qV.setText(String.format(Locale.US, "%.2f", pr.q[sel]));
        updating = false;
    }

    private void profileLabel() {
        final String n = ParamEq.curName(ctx);
        profileNote.setText(I18n.t("Profile") + ": " + n + (ParamEq.isDirty(ctx) ? " *" : ""));
        deleteBtn.setVisibility(ParamEq.isBuiltin(n) ? View.GONE : View.VISIBLE);
        for (Chip c : chips) c.setChecked(c.getText().toString().equals(n) && !ParamEq.isDirty(ctx));
    }

    private void rebuildChips() {
        presets.removeAllViews();
        chips.clear();
        for (final String name : ParamEq.names(ctx)) {
            Chip c = new Chip(ctx);
            c.setText(name);
            c.setCheckable(true);
            c.setId(View.generateViewId());
            c.setOnClickListener(v -> {
                ParamEq.use(ctx, name);
                refresh();
            });
            chips.add(c);
            presets.addView(c);
        }
        paint();
        setEnabledAll(master == null || master.isChecked());
    }

    private void refreshDevice() {
        final String key = ParamEq.deviceKey(ctx);
        final String mem = ParamEq.rememberedFor(ctx, key);
        deviceNote.setText(I18n.t("Output") + ": " + ParamEq.deviceLabel(key)
                + (mem != null ? "\n" + I18n.t("Remembered profile") + ": " + mem : ""));
    }

    private void askName() {
        final EditText in = new EditText(ctx);
        in.setSingleLine(true);
        in.setHint(I18n.t("Name"));
        final String cur = ParamEq.curName(ctx);
        if (!ParamEq.isBuiltin(cur)) in.setText(cur);
        LinearLayout box = new LinearLayout(ctx);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(in, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new ThemedDialogBuilder(ctx)
                .setTitle(I18n.t("Save profile"))
                .setView(box)
                .setPositiveButton(I18n.t("Save"), (dlg, w) -> {
                    if (ParamEq.saveAs(ctx, in.getText().toString())) {
                        rebuildChips();
                        profileLabel();
                    } else {
                        android.widget.Toast.makeText(ctx, I18n.t("Pick another name"), android.widget.Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(I18n.t("Cancel"), null)
                .show();
    }

    /** After a profile was loaded: everything on screen follows the live profile. */
    private void refresh() {
        updating = true;
        curve.setProfile(ParamEq.work(ctx));
        preS.setValue(clamp(ParamEq.work(ctx).pre, -12f, 6f));
        preV.setText(dbLabel(preS.getValue()));
        updating = false;
        rebuildChips();
        syncBand();
        profileLabel();
        refreshDevice();
        if (bassSlider != null) {
            updating = true;
            bassSlider.setValue(clamp(EqEngine.bassStrength(ctx) / 10f, 0, 100));
            updating = false;
        }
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
