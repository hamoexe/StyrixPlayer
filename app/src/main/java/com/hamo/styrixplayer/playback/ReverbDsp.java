package com.hamo.styrixplayer.playback;

/**
 * A small Freeverb-style reverb (8 comb filters + 4 all-pass filters per channel). Pure Java, no
 * Android classes, so it can run anywhere and be tested on its own. Works on interleaved 16-bit PCM
 * for 1 or 2 channels.
 */
public final class ReverbDsp {
    private static final int[] COMB = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    private static final int[] ALL = {556, 441, 341, 225};
    private static final int SPREAD = 23;           // right channel is a little longer: a wider sound

    private final int channels;
    private final float[][][] comb;     // [channel][filter][samples]
    private final int[][] combPos;
    private final float[][] combStore;
    private final float[][][] all;
    private final int[][] allPos;

    public ReverbDsp(int sampleRate, int channels) {
        this.channels = channels;
        comb = new float[channels][COMB.length][];
        combPos = new int[channels][COMB.length];
        combStore = new float[channels][COMB.length];
        all = new float[channels][ALL.length][];
        allPos = new int[channels][ALL.length];
        float k = sampleRate / 44100f;
        for (int c = 0; c < channels; c++) {
            int extra = c == 0 ? 0 : SPREAD;
            for (int i = 0; i < COMB.length; i++) comb[c][i] = new float[Math.max(8, Math.round((COMB[i] + extra) * k))];
            for (int i = 0; i < ALL.length; i++) all[c][i] = new float[Math.max(8, Math.round((ALL[i] + extra) * k))];
        }
    }

    public void clear() {
        for (int c = 0; c < channels; c++) {
            for (float[] b : comb[c]) java.util.Arrays.fill(b, 0f);
            for (float[] b : all[c]) java.util.Arrays.fill(b, 0f);
            java.util.Arrays.fill(combPos[c], 0);
            java.util.Arrays.fill(combStore[c], 0f);
            java.util.Arrays.fill(allPos[c], 0);
        }
    }

    /**
     * @param pcm   interleaved 16-bit samples, changed in place
     * @param count number of samples (frames * channels)
     * @param mix   0..1, how much reverb is added
     * @param room  0..1, size of the room (length of the tail)
     */
    public void process(short[] pcm, int count, float mix, float room) {
        final float feedback = 0.7f + 0.28f * clamp(room);
        final float damp = 0.35f;
        final float wet = 0.8f * clamp(mix);
        final float dry = 1f - 0.3f * clamp(mix);
        final int frames = count / channels;
        for (int f = 0; f < frames; f++) {
            final int base = f * channels;
            final float l = pcm[base] / 32768f;
            final float r = channels > 1 ? pcm[base + 1] / 32768f : l;
            final float in = (l + r) * 0.015f;
            for (int c = 0; c < channels; c++) {
                float sum = 0f;
                for (int i = 0; i < COMB.length; i++) {
                    float[] buf = comb[c][i];
                    int p = combPos[c][i];
                    float y = buf[p];
                    combStore[c][i] = y * (1f - damp) + combStore[c][i] * damp;
                    buf[p] = in + combStore[c][i] * feedback;
                    combPos[c][i] = ++p == buf.length ? 0 : p;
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
                float dryIn = c == 0 ? l : r;
                float v = dryIn * dry + sum * wet;
                int s = Math.round(v * 32768f);
                pcm[base + c] = (short) Math.max(-32768, Math.min(32767, s));
            }
        }
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }
}
