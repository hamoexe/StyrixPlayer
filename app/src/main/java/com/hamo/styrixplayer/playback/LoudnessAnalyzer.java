package com.hamo.styrixplayer.playback;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Decodes a song in the background and measures how loud it is. One song at a time, low priority. */
final class LoudnessAnalyzer {

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "loudness");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Set<String> QUEUED = ConcurrentHashMap.newKeySet();

    private LoudnessAnalyzer() {}

    /** Songs waiting or being measured right now. */
    static int pending() {
        return QUEUED.size();
    }

    static void enqueue(Context c, String id, Uri uri, Runnable done) {
        final Context app = c.getApplicationContext();
        if (LoudnessStore.has(app, id) || !QUEUED.add(id)) return;
        EXEC.execute(() -> {
            try {
                final double[] r = measure(app, uri);
                // a song that cannot be measured is stored as "no change" so it is not tried again
                LoudnessStore.put(app, id, r == null ? Float.NaN : (float) r[0], r == null ? 1f : (float) r[1]);
            } catch (Throwable ignored) {
                LoudnessStore.put(app, id, Float.NaN, 1f);
            } finally {
                QUEUED.remove(id);
            }
            if (done != null) done.run();
        });
    }

    /** {lufs, peak} or null. */
    @Nullable
    private static double[] measure(Context c, Uri uri) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(c, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; fmt = f; break; }
            }
            if (track < 0) return null;
            ex.selectTrack(track);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();

            int channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            int rate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            LoudnessMeter meter = new LoudnessMeter(rate, channels);
            short[] buf = new short[16384];
            final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            final long deadline = System.currentTimeMillis() + 90_000;
            while (!outDone) {
                if (System.currentTimeMillis() > deadline) return null;
                if (!inDone) {
                    int ii = codec.dequeueInputBuffer(5000);
                    if (ii >= 0) {
                        ByteBuffer b = codec.getInputBuffer(ii);
                        int n = ex.readSampleData(b, 0);
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 5000);
                if (oi >= 0) {
                    if (info.size > 0) {
                        ByteBuffer ob = codec.getOutputBuffer(oi);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                        int n = sb.remaining();
                        if (buf.length < n) buf = new short[n];
                        sb.get(buf, 0, n);
                        meter.add(buf, n, channels);
                    }
                    codec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && of.getInteger(MediaFormat.KEY_PCM_ENCODING) != android.media.AudioFormat.ENCODING_PCM_16BIT) {
                        return null;     // float decoders: not handled, left unchanged
                    }
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        int r = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (r != rate) { rate = r; meter = new LoudnessMeter(rate, channels); }
                    }
                }
            }
            final double l = meter.lufs();
            return Double.isNaN(l) ? null : new double[]{l, meter.peak()};
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) { }
            ex.release();
        }
    }
}
