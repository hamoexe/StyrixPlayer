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

    /** Lower number runs first: quick estimate, then songs about to play, then the rest of the library. */
    static final int QUICK = 0, SOON = 1, BACKGROUND = 2;

    private static final class Job implements Runnable, Comparable<Job> {
        private static final java.util.concurrent.atomic.AtomicLong SEQ = new java.util.concurrent.atomic.AtomicLong();
        final int priority;
        final long seq = SEQ.incrementAndGet();
        final Runnable body;

        Job(int priority, Runnable body) {
            this.priority = priority;
            this.body = body;
        }

        @Override
        public void run() { body.run(); }

        @Override
        public int compareTo(Job o) {
            return priority != o.priority ? Integer.compare(priority, o.priority) : Long.compare(seq, o.seq);
        }
    }

    private static final java.util.concurrent.ThreadPoolExecutor EXEC =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.PriorityBlockingQueue<Runnable>(), r -> {
                        Thread t = new Thread(r, "loudness");
                        t.setPriority(Thread.MIN_PRIORITY);
                        return t;
                    });
    /** id -> priority it is queued with (a song waiting as BACKGROUND can be moved up by queueing it again). */
    private static final ConcurrentHashMap<String, Integer> QUEUED = new ConcurrentHashMap<>();
    private static final Set<String> QUICK_QUEUED = ConcurrentHashMap.newKeySet();

    private LoudnessAnalyzer() {}

    /** Songs waiting or being measured right now. */
    static int pending() {
        return QUEUED.size();
    }

    /**
     * Measures a song. A song that is about to play (priority SOON) first gets a quick estimate from
     * 20 seconds in the middle, so its gain is ready within about a second; the full measurement follows.
     */
    static void enqueue(Context c, String id, Uri uri, int priority, Runnable done) {
        final Context app = c.getApplicationContext();
        if (LoudnessStore.has(app, id)) return;
        if (priority == SOON && !LoudnessStore.hasQuick(app, id) && QUICK_QUEUED.add(id)) {
            EXEC.execute(new Job(QUICK, () -> {
                try {
                    final double[] r = measure(app, uri, 20_000);
                    if (r != null) LoudnessStore.putQuick(app, id, (float) r[0], (float) r[1]);
                } catch (Throwable ignored) {
                    // the full measurement still follows
                } finally {
                    QUICK_QUEUED.remove(id);
                }
                if (done != null) done.run();
            }));
        }
        final Integer queuedAt = QUEUED.get(id);
        if (queuedAt != null && queuedAt <= priority) return;
        QUEUED.put(id, priority);
        EXEC.execute(new Job(priority, () -> {
            if (LoudnessStore.has(app, id)) return;     // an earlier, lower-priority copy of this job
            try {
                final double[] r = measure(app, uri, 0);
                // a song that cannot be measured is stored as "no change" so it is not tried again
                LoudnessStore.put(app, id, r == null ? Float.NaN : (float) r[0], r == null ? 1f : (float) r[1]);
            } catch (Throwable ignored) {
                LoudnessStore.put(app, id, Float.NaN, 1f);
            } finally {
                QUEUED.remove(id);
            }
            if (done != null) done.run();
        }));
    }

    /** {lufs, peak} or null. limitMs > 0: only about that much audio, from a quarter into the song. */
    @Nullable
    private static double[] measure(Context c, Uri uri, long limitMs) {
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
            long framesLeft = Long.MAX_VALUE;
            if (limitMs > 0) {
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    final long durUs = fmt.getLong(MediaFormat.KEY_DURATION);
                    if (durUs > 60_000_000L) ex.seekTo(durUs / 4, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                }
                framesLeft = -1;     // set below once the sample rate is known
            }
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();

            int channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            int rate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            LoudnessMeter meter = new LoudnessMeter(rate, channels);
            if (limitMs > 0) framesLeft = rate * limitMs / 1000;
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
                        if (limitMs > 0) {
                            framesLeft -= n / Math.max(1, channels);
                            if (framesLeft <= 0) outDone = true;
                        }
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
                        if (r != rate) {
                            rate = r;
                            meter = new LoudnessMeter(rate, channels);
                            if (limitMs > 0) framesLeft = rate * limitMs / 1000;
                        }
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
