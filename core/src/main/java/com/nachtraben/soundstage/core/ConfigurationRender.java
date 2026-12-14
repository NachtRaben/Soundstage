package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.dsp.SpeakerVoicing;

import java.util.TreeMap;

public final class ConfigurationRender {

    public static final int WARMUP_FRAMES = PcmRing.MAX_DELAY_FRAMES;

    public static final int RETAINED_FRAMES = PcmRing.RETAINED_FRAMES;

    public interface Frames {
        byte[] stereo(long sequence);

        short[] surround(long sequence);

        // The frame decoded as one channel, or null when there is none.
        default short[] mono(long sequence) {
            return null;
        }
    }

    public record Config(ChannelMode mode, SpeakerAcoustics acoustics, boolean subwoofer, int crossoverHz,
                         SurroundDownmix.Layout layout) {
        // The held config when it already is these settings, so a voice asking every frame builds one only on a change.
        public static Config of(Config held, ChannelMode mode, SpeakerAcoustics acoustics, boolean subwoofer,
                                int crossoverHz, SurroundDownmix.Layout layout) {
            if (held != null && held.mode == mode && held.acoustics == acoustics && held.subwoofer == subwoofer
                    && held.crossoverHz == crossoverHz && held.layout == layout) {
                return held;
            }
            return new Config(mode, acoustics, subwoofer, crossoverHz, layout);
        }
    }

    private final Config config;
    private final int sampleRate;
    private final AcousticsData data;
    private final TreeMap<Long, float[]> rendered = new TreeMap<>();
    private RenderState state;
    private long renderedThrough = Long.MIN_VALUE;

    public ConfigurationRender(Config config, int sampleRate, AcousticsData data) {
        this.config = config;
        this.sampleRate = sampleRate;
        this.data = data;
        this.state = newState();
    }

    private RenderState newState() {
        RenderState fresh = new RenderState();
        if (config.acoustics() != null) {
            fresh.dsp().useChain(config, SpeakerVoicing.forSpeaker(data, config.acoustics(), config.subwoofer(),
                    sampleRate, config.crossoverHz()));
        }
        return fresh;
    }

    public synchronized float[] at(long sequence, Frames frames) {
        float[] held = rendered.get(sequence);
        if (held != null) return held;
        if (frames.stereo(sequence) == null) return null;
        if (renderedThrough != Long.MIN_VALUE && sequence <= renderedThrough
                && renderedThrough - sequence <= RETAINED_FRAMES) {
            return renderAside(sequence, frames);
        }
        long from;
        if (renderedThrough != Long.MIN_VALUE && sequence > renderedThrough
                && sequence - renderedThrough <= WARMUP_FRAMES) {
            from = renderedThrough + 1;
        } else {
            state = newState();
            rendered.clear();
            from = sequence - WARMUP_FRAMES;
        }
        for (long s = from; s <= sequence; s++) {
            float[] mono = renderOne(state, s, frames);
            if (mono != null) rendered.put(s, mono);
        }
        renderedThrough = sequence;
        prune();
        return rendered.get(sequence);
    }

    private float[] renderAside(long sequence, Frames frames) {
        RenderState aside = newState();
        long start = sequence - WARMUP_FRAMES;
        long first = rendered.isEmpty() ? Long.MAX_VALUE : rendered.firstKey();
        float[] last = null;
        for (long s = start; s <= sequence; s++) {
            float[] mono = renderOne(aside, s, frames);
            if (mono == null) continue;
            last = mono;
            // Frames the in-order render holds keep its history; the one asked for is kept if it was a hole.
            if (s >= first && s != sequence) continue;
            rendered.putIfAbsent(s, mono);
        }
        prune();
        return last;
    }

    private float[] renderOne(RenderState using, long sequence, Frames frames) {
        byte[] stereo = frames.stereo(sequence);
        if (stereo == null) return null;
        return SpeakerOutput.renderMono(stereo, frames.surround(sequence), frames.mono(sequence), config.layout(),
                config.mode(), using);
    }

    private void prune() {
        while (rendered.size() > RETAINED_FRAMES) {
            if (rendered.pollFirstEntry() == null) break;
        }
    }
}
