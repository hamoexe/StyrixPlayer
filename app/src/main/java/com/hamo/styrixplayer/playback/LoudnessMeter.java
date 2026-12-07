package com.hamo.styrixplayer.playback;

/**
 * Integrated loudness in LUFS (ITU-R BS.1770 / EBU R128): K-weighting, 400 ms blocks every 100 ms,
 * absolute gate at -70 LUFS and relative gate 10 LU below the average. Feed interleaved 16-bit
 * samples; read {@link #lufs()} and {@link #peak()} at the end.
 */
public final class LoudnessMeter {

    private final int ch;
    private final double[] b1 = new double[3], a1 = new double[3], b2 = new double[3], a2 = new double[3];
    private final double[][] z1, z2;            // filter memory per channel: stage 1 and stage 2
    private final int hop;                       // samples per 100 ms
    private double hopEnergy;                    // sum of squares (all channels) in the current hop
    private int hopCount;
    private final double[] lastHops = new double[4];
    private int hopsSeen;
    private double[] blocks = new double[1024];  // mean-square energy of each 400 ms block
    private int blockN;
    private float peak;

    public LoudnessMeter(int sampleRate, int channels) {
        ch = Math.max(1, Math.min(2, channels));  // more than two channels: only the first two count
        hop = Math.max(1, sampleRate / 10);
        // stage 1: high shelf (head effects)
        double g = 3.999843853973347, q = 0.7071752369554196, fc = 1681.9744509555319;
        double k = Math.tan(Math.PI * fc / sampleRate);
        double vh = Math.pow(10, g / 20), vb = Math.pow(vh, 0.4996667741545416);
        double a0 = 1 + k / q + k * k;
        b1[0] = (vh + vb * k / q + k * k) / a0;
        b1[1] = 2 * (k * k - vh) / a0;
        b1[2] = (vh - vb * k / q + k * k) / a0;
        a1[1] = 2 * (k * k - 1) / a0;
        a1[2] = (1 - k / q + k * k) / a0;
        // stage 2: high pass (RLB weighting)
        q = 0.5003270373238773;
        fc = 38.13547087602444;
        k = Math.tan(Math.PI * fc / sampleRate);
        a0 = 1 + k / q + k * k;
        b2[0] = 1;
        b2[1] = -2;
        b2[2] = 1;
        a2[1] = 2 * (k * k - 1) / a0;
        a2[2] = (1 - k / q + k * k) / a0;
        z1 = new double[ch][2];
        z2 = new double[ch][2];
    }

    /** n = number of shorts in interleaved (frames * channelsInInput). */
    public void add(short[] interleaved, int n, int inputChannels) {
        final int step = Math.max(1, inputChannels);
        for (int i = 0; i + step - 1 < n; i += step) {
            double e = 0;
            for (int c = 0; c < ch; c++) {
                final float s = interleaved[i + c] / 32768f;
                final float as = Math.abs(s);
                if (as > peak) peak = as;
                double y = filter(z1[c], b1, a1, s);
                y = filter(z2[c], b2, a2, y);
                e += y * y;
            }
            hopEnergy += e;
            if (++hopCount >= hop) endHop();
        }
    }

    private static double filter(double[] z, double[] b, double[] a, double x) {
        final double y = b[0] * x + z[0];      // transposed direct form II
        z[0] = b[1] * x - a[1] * y + z[1];
        z[1] = b[2] * x - a[2] * y;
        return y;
    }

    private void endHop() {
        final double ms = hopEnergy / hop;     // mean square summed over channels
        hopEnergy = 0;
        hopCount = 0;
        lastHops[hopsSeen % 4] = ms;
        hopsSeen++;
        if (hopsSeen >= 4) {
            double sum = 0;
            for (double v : lastHops) sum += v;
            if (blockN == blocks.length) blocks = java.util.Arrays.copyOf(blocks, blockN * 2);
            blocks[blockN++] = sum / 4;
        }
    }

    private static double toLufs(double energy) {
        return -0.691 + 10 * Math.log10(Math.max(energy, 1e-12));
    }

    /** Integrated loudness, or NaN when the song was too short or silent. */
    public double lufs() {
        double sum = 0;
        int n = 0;
        for (int i = 0; i < blockN; i++) {
            if (toLufs(blocks[i]) > -70) { sum += blocks[i]; n++; }
        }
        if (n == 0) return Double.NaN;
        final double relGate = toLufs(sum / n) - 10;
        double sum2 = 0;
        int n2 = 0;
        for (int i = 0; i < blockN; i++) {
            if (toLufs(blocks[i]) > relGate) { sum2 += blocks[i]; n2++; }
        }
        return n2 == 0 ? Double.NaN : toLufs(sum2 / n2);
    }

    /** Highest sample seen, 0..1. */
    public float peak() {
        return peak;
    }
}
