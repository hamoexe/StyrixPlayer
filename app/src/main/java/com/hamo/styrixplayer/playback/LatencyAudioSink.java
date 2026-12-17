package com.hamo.styrixplayer.playback;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;

import java.nio.ByteBuffer;

/**
 * Measures how long the sound takes from the player to the speaker: the time of the newest audio handed to the
 * output minus the time of the audio that is playing right now. The visualizer waits exactly that long before
 * it draws what it heard, so it stays in step on any phone and any headphones.
 */
@OptIn(markerClass = UnstableApi.class)
final class LatencyAudioSink extends ForwardingAudioSink {
    private volatile long newestUs = C.TIME_UNSET;

    LatencyAudioSink(AudioSink sink) {
        super(sink);
    }

    @Override
    public boolean handleBuffer(ByteBuffer buffer, long presentationTimeUs, int encodedAccessUnitCount)
            throws InitializationException, WriteException {
        newestUs = presentationTimeUs;
        SpectrumTap.get().beginBuffer(presentationTimeUs);
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount);
    }

    @Override
    public long getCurrentPositionUs(boolean sourceEnded) {
        final long pos = super.getCurrentPositionUs(sourceEnded);
        final long newest = newestUs;
        if (pos != CURRENT_POSITION_NOT_SET) SpectrumTap.get().notePosition(pos);
        if (pos != CURRENT_POSITION_NOT_SET && newest != C.TIME_UNSET) {
            final long lat = newest - pos;
            if (lat >= 0 && lat < 4_000_000L) SpectrumTap.get().noteLatency(lat * 1000L);
        }
        return pos;
    }

    @Override
    public void flush() {
        newestUs = C.TIME_UNSET;
        super.flush();
    }

    @Override
    public void reset() {
        newestUs = C.TIME_UNSET;
        super.reset();
    }
}
