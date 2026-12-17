package com.hamo.styrixplayer.playback;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor;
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
        // Skip silence, gentler than the default: only gaps of 0.7 s or more that are really quiet
        // (about -50 dB), and a quarter second of the quiet is kept on each side so nothing sounds cut.
        final SilenceSkippingAudioProcessor silence = new SilenceSkippingAudioProcessor(
                700_000L, 250_000L, (short) 100);
        // The speed is set on the audio track itself (Android 6+): the player no longer restarts its own
        // time stretcher at every small step, which is what made fast speed changes sound harsh.
        final AudioSink sink = new DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(true)
                .setAudioProcessorChain(new DefaultAudioSink.DefaultAudioProcessorChain(
                        chain, silence, new SonicAudioProcessor()))
                .build();
        // only the main player feeds the visualizer, so only it needs to know how late the sound arrives
        return viz ? new LatencyAudioSink(sink) : sink;
    }
}
