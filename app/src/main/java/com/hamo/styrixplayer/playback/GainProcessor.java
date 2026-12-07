package com.hamo.styrixplayer.playback;

import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/**
 * Volume gain (up or down) as a step in the player's own audio chain, used for volume
 * normalization. The gain glides to a new value instead of jumping, and peaks that the gain pushes
 * past full scale are rounded off softly instead of clipping.
 */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public final class GainProcessor extends BaseAudioProcessor {

    private volatile float target = 1f;
    private float cur = 1f;
    private volatile boolean jump;
    private float alpha = 0.0005f;
    private int channels = 2;

    /** Sets the gain in dB. immediate: no glide (a player that has just been created). */
    public void setGainDb(float db, boolean immediate) {
        target = (float) Math.pow(10.0, db / 20.0);
        if (immediate) jump = true;
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat input) throws UnhandledAudioFormatException {
        if (input.encoding != C.ENCODING_PCM_16BIT || input.channelCount < 1) {
            return AudioFormat.NOT_SET;      // anything else passes through untouched
        }
        channels = input.channelCount;
        alpha = (float) (1.0 - Math.exp(-1.0 / (0.15 * input.sampleRate)));   // about 150 ms glide
        return input;
    }

    @Override
    public void queueInput(ByteBuffer in) {
        final int size = in.remaining();
        if (size == 0) return;
        final ByteBuffer out = replaceOutputBuffer(size);
        final float tgt = target;
        if (jump) {
            cur = tgt;
            jump = false;
        }
        if (cur == tgt && tgt == 1f) {
            out.put(in);
        } else {
            final int frames = size / (2 * channels);
            for (int f = 0; f < frames; f++) {
                if (Math.abs(tgt - cur) < 1e-4f) cur = tgt; else cur += (tgt - cur) * alpha;
                for (int c = 0; c < channels; c++) {
                    float v = in.getShort() * cur / 32768f;
                    final float av = Math.abs(v);
                    if (av > 0.9f) {
                        v = Math.copySign(0.9f + 0.1f * (float) Math.tanh((av - 0.9f) / 0.1f), v);
                    }
                    int s = Math.round(v * 32767f);
                    out.putShort((short) Math.max(-32768, Math.min(32767, s)));
                }
            }
            while (in.hasRemaining()) out.put(in.get());     // odd trailing bytes, never expected
        }
        out.flip();
    }

    @Override
    protected void onFlush() { }

    @Override
    protected void onReset() {
        cur = target;
    }
}
