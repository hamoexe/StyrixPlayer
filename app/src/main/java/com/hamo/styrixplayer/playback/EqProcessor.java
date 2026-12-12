package com.hamo.styrixplayer.playback;

import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/**
 * The equalizer as a step in the player's own audio chain: up to ten peaking filters and a preamp
 * from {@link ParamEq}. It follows the live settings (a new snapshot is picked up between buffers),
 * and when the equalizer is off or flat the audio passes through untouched. Peaks past full scale
 * are rounded off softly instead of clipping.
 */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public final class EqProcessor extends BaseAudioProcessor {

    private int channels = 2;
    private int rate = 44100;
    private int seen = -1;
    private boolean active;
    private float gain = 1f;
    private int nb;
    private float[] b0 = new float[ParamEq.N], b1 = new float[ParamEq.N], b2 = new float[ParamEq.N];
    private float[] a1 = new float[ParamEq.N], a2 = new float[ParamEq.N];
    private float[] z1 = new float[ParamEq.N * 8], z2 = new float[ParamEq.N * 8];

    @Override
    protected AudioFormat onConfigure(AudioFormat input) throws UnhandledAudioFormatException {
        if (input.encoding != C.ENCODING_PCM_16BIT || input.channelCount < 1 || input.channelCount > 8) {
            return AudioFormat.NOT_SET;
        }
        channels = input.channelCount;
        rate = input.sampleRate;
        seen = -1;
        return input;
    }

    private void refresh() {
        final int v = ParamEq.version();
        if (v == seen) return;
        seen = v;
        final ParamEq.Config c = ParamEq.config();
        active = c.active;
        gain = c.gain;
        final int before = nb;
        int n = 0;
        for (int i = 0; i < ParamEq.N; i++) {
            if (Math.abs(c.db[i]) < 0.05f || c.hz[i] >= rate * 0.45f) continue;
            final double[] k = ParamEq.coef(c.hz[i], c.db[i], c.q[i], rate);
            b0[n] = (float) k[0];
            b1[n] = (float) k[1];
            b2[n] = (float) k[2];
            a1[n] = (float) k[3];
            a2[n] = (float) k[4];
            n++;
        }
        nb = n;
        if (n != before) {
            java.util.Arrays.fill(z1, 0f);
            java.util.Arrays.fill(z2, 0f);
        }
    }

    @Override
    public void queueInput(ByteBuffer in) {
        final int size = in.remaining();
        if (size == 0) return;
        refresh();
        final ByteBuffer out = replaceOutputBuffer(size);
        if (!active) {
            out.put(in);
            out.flip();
            return;
        }
        final int frames = size / (2 * channels);
        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < channels; c++) {
                float x = in.getShort() / 32768f * gain;
                for (int b = 0; b < nb; b++) {
                    final int s = b * 8 + c;
                    final float y = b0[b] * x + z1[s];
                    z1[s] = b1[b] * x - a1[b] * y + z2[s];
                    z2[s] = b2[b] * x - a2[b] * y;
                    x = y;
                }
                final float ax = Math.abs(x);
                if (ax > 0.9f) {
                    x = Math.copySign(0.9f + 0.1f * (float) Math.tanh((ax - 0.9f) / 0.1f), x);
                }
                final int s16 = Math.round(x * 32767f);
                out.putShort((short) Math.max(-32768, Math.min(32767, s16)));
            }
        }
        while (in.hasRemaining()) out.put(in.get());
        out.flip();
    }

    @Override
    protected void onFlush() {
        java.util.Arrays.fill(z1, 0f);
        java.util.Arrays.fill(z2, 0f);
        seen = -1;
    }

    @Override
    protected void onReset() {
        onFlush();
    }
}
