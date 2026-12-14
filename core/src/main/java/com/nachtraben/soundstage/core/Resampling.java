package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.natives.samplerate.SampleRateConverter;
import com.sedmelluq.discord.lavaplayer.natives.samplerate.SampleRateConverter.ResamplingType;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration.ResamplingQuality;

// The one place the resampling setting meets LavaPlayer: the stereo pipeline and the 5.1 tap both convert with it.
public final class Resampling implements AutoCloseable {

    public static final ResamplingQuality DEFAULT = ResamplingQuality.HIGH;
    private static final int CHUNK = 4096;

    // Receives each run of converted samples, one array per channel, the first count of each valid.
    @FunctionalInterface
    public interface Sink {
        void accept(float[][] samples, int count);
    }

    private final SampleRateConverter[] converters;
    private final SampleRateConverter.Progress progress = new SampleRateConverter.Progress();
    private final float[][] out;

    public Resampling(ResamplingQuality quality, int channels, int sourceRate, int targetRate) {
        ResamplingType type = typeOf(quality);
        converters = new SampleRateConverter[channels];
        out = new float[channels][CHUNK];
        for (int c = 0; c < channels; c++) converters[c] = new SampleRateConverter(type, 1, sourceRate, targetRate);
    }

    // LavaPlayer's own mapping, which it keeps private.
    public static ResamplingType typeOf(ResamplingQuality quality) {
        return switch (quality) {
            case HIGH -> ResamplingType.SINC_MEDIUM_QUALITY;
            case MEDIUM -> ResamplingType.SINC_FASTEST;
            default -> ResamplingType.LINEAR;
        };
    }

    // Feeds the first frames of each channel's array, as LavaPlayer's resampling filter does.
    public void process(float[][] in, int frames, Sink sink) {
        int offset = 0;
        int left = frames;
        int made;
        do {
            for (int c = 0; c < converters.length; c++) {
                converters[c].process(in[c], offset, left, out[c], 0, CHUNK, false, progress);
            }
            offset += progress.getInputUsed();
            left -= progress.getInputUsed();
            made = progress.getOutputGenerated();
            if (made > 0) sink.accept(out, made);
        } while (left > 0 || made == CHUNK);
    }

    public void reset() {
        for (SampleRateConverter converter : converters) converter.reset();
    }

    @Override
    public void close() {
        for (SampleRateConverter converter : converters) converter.close();
    }
}
