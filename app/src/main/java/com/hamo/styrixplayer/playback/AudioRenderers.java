package com.hamo.styrixplayer.playback;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;

/**
 * The app's audio output: volume gain (normalization), the equalizer, reverb, and (main player only) the feed for
 * the visualizer. {@link #lastGain} is the gain step of the player that was built last.
 */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public final class AudioRenderers extends DefaultRenderersFactory {

    private final boolean viz;
    @Nullable public GainProcessor lastGain;

    public AudioRenderers(Context context, boolean viz) {
        super(context);
        this.viz = viz;
    }

    @Override
    protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                       boolean enableAudioTrackPlaybackParams) {
        final GainProcessor gain = new GainProcessor();
        lastGain = gain;
        final AudioProcessor[] chain = viz
                ? new AudioProcessor[]{gain, new EqProcessor(), new ReverbProcessor(),
                        new TeeAudioProcessor(SpectrumTap.get())}
                : new AudioProcessor[]{gain, new EqProcessor(), new ReverbProcessor()};
        return new DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(chain)
                .build();
    }
}
