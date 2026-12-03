package com.hamo.styrixplayer.playback;

/**
 * A Freeverb-style reverb (8 comb filters + 4 all-pass filters per channel) with the controls of a
 * studio reverb: wet amount, stereo width, high-frequency damping, room size, pre-delay and a low-cut
 * on what goes into the reverb. Pure Java, no Android classes, so it can be tested on its own. Works
 * on interleaved 16-bit PCM, 1 or 2 channels.
 */
public final class ReverbDsp {
    private static final int[] COMB = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    private static final int[] ALL = {556, 441, 341, 225};
    private static final int SPREAD = 23;           // right channel is a little longer: a wider sound
    private static final float MAX_ROOM_SCALE = 2.2f;
    private static final float MAX_PREDELAY_S = 0.25f;

    private final int channels;
    private final float rate;                       // sample rate / 44100
    private final int sampleRate;
    private final float[][][] comb;                 // [channel][filter][samples]
    private final int[][] combLen;                  // active length (changes with the room size)
    private final int[][] combPos;
    private final float[][] combStore;
    private final float[][][] all;
    private final int[][] allPos;
    private final float[] pre;                      // pre-delay line (mono)
    private int prePos;
    private float hpIn, hpOut;                      // one-pole high-pass state
    private float lastRoom = -1f;

    public ReverbDsp(int sampleRate, int channels) {
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.rate = sampleRate / 44100f;
        comb = new float[channels][COMB.length][];
        combLen = new int[channels][COMB.length];
        combPos = new int[channels][COMB.length];
        combStore = new float[channels][COMB.length];
        all = new float[channels][ALL.length][];
        allPos = new int[channels][ALL.length];
        for (int c = 0; c < channels; c++) {
            int extra = c == 0 ? 0 : SPREAD;
            for (int i = 0; i < COMB.length; i++) {
                comb[c][i] = new float[Math.round((COMB[i] + extra) * rate * MAX_ROOM_SCALE) + 8];
            }
            for (int i = 0; i < ALL.length; i++) all[c][i] = new float[Math.max(8, Math.round((ALL[i] + extra) * rate))];
        }
        pre = new float[Math.round(sampleRate * MAX_PREDELAY_S) + 8];
        setRoom(0.5f);
    }

    public void clear() {
        for (int c = 0; c < channels; c++) {
            for (float[] b : comb[c]) java.util.Arrays.fill(b, 0f);
            for (float[] b : all[c]) java.util.Arrays.fill(b, 0f);
            java.util.Arrays.fill(combPos[c], 0);
            java.util.Arrays.fill(combStore[c], 0f);
            java.util.Arrays.fill(allPos[c], 0);
        }
        java.util.Arrays.fill(pre, 0f);
        prePos = 0;
        hpIn = hpOut = 0f;
    }

    /** Bigger room = longer delays (and, in process(), a longer tail). */
    private void setRoom(float room) {
        lastRoom = room;
        float scale = 0.7f + 1.5f * room;           // 0.7x .. 2.2x
        for (int c = 0; c < channels; c++) {
            int extra = c == 0 ? 0 : SPREAD;
            for (int i = 0; i < COMB.length; i++) {
                int len = Math.max(8, Math.round((COMB[i] + extra) * rate * scale));
                combLen[c][i] = len;
                if (combPos[c][i] >= len) combPos[c][i] = 0;
            }
        }
    }

    /**
     * @param pcm       interleaved 16-bit samples, changed in place
     * @param count     number of samples (frames * channels)
     * @param wet       0..1, how much reverb is added
     * @param room      0..1, size of the room (delay lengths and tail)
     * @param damping   0..1, how much the highs die away in the tail
     * @param width     0..1, stereo spread of the reverb (1 = full)
     * @param preDelayMs 0..250, gap before the reverb starts
     * @param lowCutHz  20..1000, bass removed from what feeds the reverb
     */
    public void process(short[] pcm, int count, float wet, float room, float damping, float width,
                        float preDelayMs, float lowCutHz) {
        room = clamp(room);
        if (Math.abs(room - lastRoom) > 0.01f) setRoom(room);
        final float feedback = 0.72f + 0.265f * room;           // up to ~0.985: a tail of many seconds
        final float damp = 0.02f + 0.88f * clamp(damping);
        final float wetGain = 1.6f * clamp(wet);                // roughly twice the first version
        final float dry = 1f - 0.3f * clamp(wet);
        final float w = clamp(width);
        final float same = 0.5f + 0.5f * w, cross = 0.5f - 0.5f * w;
        final int delay = Math.min(pre.length - 1, Math.max(0, Math.round(preDelayMs * 0.001f * sampleRate)));
        final float fc = Math.max(20f, Math.min(1000f, lowCutHz));
        final float rc = 1f / (2f * (float) Math.PI * fc);
        final float dt = 1f / sampleRate;
        final float hp = rc / (rc + dt);
        final int frames = count / channels;
        final float[] sums = new float[2];
        for (int f = 0; f < frames; f++) {
            final int base = f * channels;
            final float l = pcm[base] / 32768f;
            final float r = channels > 1 ? pcm[base + 1] / 32768f : l;

            // what feeds the reverb: pre-delay, then low-cut
            float x = (l + r) * 0.015f;
            pre[prePos] = x;
            int rp = prePos - delay;
            if (rp < 0) rp += pre.length;
            float delayed = pre[rp];
            if (++prePos == pre.length) prePos = 0;
            float in = hp * (hpOut + delayed - hpIn);
            hpIn = delayed;
            hpOut = in;

            for (int c = 0; c < channels; c++) {
                float sum = 0f;
                for (int i = 0; i < COMB.length; i++) {
                    float[] buf = comb[c][i];
                    int p = combPos[c][i];
                    float y = buf[p];
                    combStore[c][i] = y * (1f - damp) + combStore[c][i] * damp;
                    buf[p] = in + combStore[c][i] * feedback;
                    combPos[c][i] = ++p >= combLen[c][i] ? 0 : p;
                    sum += y;
                }
                for (int i = 0; i < ALL.length; i++) {
                    float[] buf = all[c][i];
                    int p = allPos[c][i];
                    float b = buf[p];
                    float out = -sum + b;
                    buf[p] = sum + b * 0.5f;
                    allPos[c][i] = ++p == buf.length ? 0 : p;
                    sum = out;
                }
                sums[c] = sum;
            }
            if (channels > 1) {
                float a = sums[0] * same + sums[1] * cross;
                float b = sums[1] * same + sums[0] * cross;
                sums[0] = a;
                sums[1] = b;
            }
            for (int c = 0; c < channels; c++) {
                float v = (c == 0 ? l : r) * dry + sums[c] * wetGain;
                pcm[base + c] = toShort(soft(v));
            }
        }
    }

    /** Gentle limiter so a loud song plus a big wet signal never clips harshly. */
    private static float soft(float v) {
        float a = Math.abs(v);
        if (a <= 0.85f) return v;
        float o = 0.85f + 0.15f * (float) Math.tanh((a - 0.85f) / 0.15f);
        return v < 0 ? -o : o;
    }

    private static short toShort(float v) {
        int s = Math.round(v * 32767f);
        return (short) Math.max(-32768, Math.min(32767, s));
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }
}
