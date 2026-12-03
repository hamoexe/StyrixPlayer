package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/**
 * Reverb as a step in the player's own audio chain (not a phone effect), so it behaves the same on
 * every device and for every song. The amount and room size are read live from {@link Settings}.
 */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public final class ReverbProcessor extends BaseAudioProcessor {

    /** Saved, live reverb settings shared by the player and the equalizer dialog. */
    public static final class Settings {
        private static final String NAME = "equalizer";
        public static volatile float mix;                 // wet, 0..1, 0 = off
        public static volatile float room = 0.6f;         // 0..1
        public static volatile float damping = 0.5f;      // high frequency damping, 0..1
        public static volatile float width = 1f;          // stereo width, 0..1
        public static volatile float preDelayMs = 0f;     // 0..250
        public static volatile float lowCutHz = 100f;     // 20..1000

        private Settings() {}

        public static void load(Context c) {
            SharedPreferences sp = c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
            mix = sp.getInt("reverb_mix", 0) / 100f;
            room = sp.getInt("reverb_room", 60) / 100f;
            damping = sp.getInt("reverb_damp", 50) / 100f;
            width = sp.getInt("reverb_width", 100) / 100f;
            preDelayMs = sp.getInt("reverb_pre", 0);
            lowCutHz = sp.getInt("reverb_lowcut", 100);
        }

        public static void save(Context c) {
            c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
                    .putInt("reverb_mix", Math.round(mix * 100f))
                    .putInt("reverb_room", Math.round(room * 100f))
                    .putInt("reverb_damp", Math.round(damping * 100f))
                    .putInt("reverb_width", Math.round(width * 100f))
                    .putInt("reverb_pre", Math.round(preDelayMs))
                    .putInt("reverb_lowcut", Math.round(lowCutHz)).apply();
        }
    }

    @Nullable private ReverbDsp dsp;
    private short[] scratch = new short[0];

    @Override
    protected AudioFormat onConfigure(AudioFormat input) throws UnhandledAudioFormatException {
        if (input.encoding != C.ENCODING_PCM_16BIT || input.channelCount < 1 || input.channelCount > 2) {
            return AudioFormat.NOT_SET;      // anything else passes through untouched
        }
        dsp = new ReverbDsp(input.sampleRate, input.channelCount);
        return input;
    }

    @Override
    public void queueInput(ByteBuffer in) {
        int size = in.remaining();
        if (size == 0) return;
        ByteBuffer out = replaceOutputBuffer(size);
        final float mix = Settings.mix;
        final ReverbDsp d = dsp;
        if (d == null || mix < 0.005f) {
            out.put(in);
        } else {
            int n = size / 2;
            if (scratch.length < n) scratch = new short[n];
            for (int i = 0; i < n; i++) scratch[i] = in.getShort();
            d.process(scratch, n, mix, Settings.room, Settings.damping, Settings.width,
                    Settings.preDelayMs, Settings.lowCutHz);
            for (int i = 0; i < n; i++) out.putShort(scratch[i]);
            while (in.hasRemaining()) out.put(in.get());   // odd trailing byte, never expected
        }
        out.flip();
    }

    @Override
    protected void onFlush() {
        if (dsp != null) dsp.clear();
    }

    @Override
    protected void onReset() {
        dsp = null;
        scratch = new short[0];
    }
}
