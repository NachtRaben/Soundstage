package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.ConeExcursionModel;
import com.nachtraben.soundstage.core.LevelMeterModel;
import com.nachtraben.soundstage.core.PcmRing;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.SurroundDownmix;
import com.nachtraben.soundstage.core.TraceBuffer;
import com.nachtraben.soundstage.core.acoustics.BandEq;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Driver;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.dsp.FilterChain;
import com.nachtraben.soundstage.core.dsp.SpeakerVoicing;

import java.util.function.LongFunction;

public final class SpeakerAnimation {

    // The hold is the planner's own band shape for it, kept while it moves less than a step, so it changes rarely.
    public record Key(ChannelMode channel, SpeakerAcoustics acoustics, float gain,
                      boolean subwooferLinked, int crossoverHz, SurroundDownmix.Layout layout, BandEq.Target hold) {
        // The held key when it already is these settings, so a speaker asking every frame builds one only on a change.
        public static Key of(Key held, ChannelMode channel, SpeakerAcoustics acoustics, float gain,
                             boolean subwooferLinked, int crossoverHz, SurroundDownmix.Layout layout,
                             BandEq.Target hold) {
            if (held != null && held.channel == channel && held.acoustics == acoustics
                    && Float.compare(held.gain, gain) == 0 && held.subwooferLinked == subwooferLinked
                    && held.crossoverHz == crossoverHz && held.layout == layout && held.hold == hold) {
                return held;
            }
            return new Key(channel, acoustics, gain, subwooferLinked, crossoverHz, layout, hold);
        }
    }

    static final int WARMUP_FRAMES = PcmRing.MAX_DELAY_FRAMES;

    private static final int HISTORY_FRAMES = PcmRing.RETAINED_FRAMES;

    private final SpeakerAcoustics acoustics;
    private final float gain;
    private final boolean samplesCarryRollOff;
    private final TraceBuffer excursionTrace = new TraceBuffer(HISTORY_FRAMES);
    private final TraceBuffer levelTrace = new TraceBuffer(HISTORY_FRAMES);
    // A passive radiator's own travel, for a kind whose box has one; null otherwise.
    private final TraceBuffer radiatorTrace;
    private final FilterChain hold;

    private final AcousticsData model;
    private ConeExcursionModel excursionModel;
    private LevelMeterModel levelModel;
    private FilterChain levelHold = FilterChain.FLAT;
    private float[] levelScratch = new float[0];

    private long tracedSequence = Long.MIN_VALUE;
    private long levelTracedSequence = Long.MIN_VALUE;

    SpeakerAnimation(Key key, AcousticsData model) {
        this.acoustics = key.acoustics();
        this.gain = key.gain();
        this.model = model;
        this.samplesCarryRollOff = SpeakerVoicing.keepsNaturalHighPass(model, key.acoustics(),
                key.subwooferLinked(), key.crossoverHz());
        this.hold = key.hold() == null ? FilterChain.FLAT : key.hold().chain();
        KindSpec kind = key.acoustics() == null ? null : model.kinds().of(key.acoustics());
        this.radiatorTrace = kind != null && kind.driver.box() == Driver.Box.PASSIVE_RADIATOR
                ? new TraceBuffer(HISTORY_FRAMES) : null;
    }

    // Frames past the one needed are traced only while they have arrived, so a late frame is never left a hole.
    synchronized void animateThrough(long through, int ahead, LongFunction<float[]> renderedAt, float sampleRate) {
        if (through < 0) return;
        animateRequired(through, renderedAt, sampleRate);
        for (long s = tracedSequence + 1; s <= through + ahead && tracedSequence >= through; s++) {
            float[] mono = renderedAt.apply(s);
            if (mono == null) return;
            trace(s, mono, sampleRate);
        }
    }

    private void animateRequired(long through, LongFunction<float[]> renderedAt, float sampleRate) {
        if (tracedSequence != Long.MIN_VALUE && through <= tracedSequence) {
            if (tracedSequence - through <= HISTORY_FRAMES) return;
            tracedSequence = Long.MIN_VALUE;
        }
        long from;
        if (tracedSequence != Long.MIN_VALUE && through - tracedSequence <= WARMUP_FRAMES) {
            from = tracedSequence + 1;
        } else {
            excursionModel = null;
            from = through - WARMUP_FRAMES;
        }
        for (long s = from; s <= through; s++) {
            float[] mono = renderedAt.apply(s);
            if (mono == null) continue;
            trace(s, mono, sampleRate);
        }
    }

    // Level metering is only needed by speakers with an LED meter (and diagnostic reads), so it warms lazily.
    synchronized void animateLevelThrough(long through, LongFunction<float[]> renderedAt, float sampleRate) {
        if (through < 0) return;
        if (levelTracedSequence != Long.MIN_VALUE && through <= levelTracedSequence) {
            if (levelTracedSequence - through <= HISTORY_FRAMES) return;
            levelTracedSequence = Long.MIN_VALUE;
        }
        long from;
        if (levelTracedSequence != Long.MIN_VALUE && through - levelTracedSequence <= WARMUP_FRAMES) {
            from = levelTracedSequence + 1;
        } else {
            levelModel = null;
            from = through - WARMUP_FRAMES;
        }
        for (long s = from; s <= through; s++) {
            float[] mono = renderedAt.apply(s);
            if (mono == null) continue;
            levelTracedSequence = s;
            if (levelModel == null) {
                levelModel = new LevelMeterModel(sampleRate);
                levelHold = hold.copy();
            }
            levelTrace.record(s, levelModel.trace(held(mono), gain));
        }
    }

    // The level as played: the same hold the cones take, on a copy with its own filter state.
    private float[] held(float[] mono) {
        if (levelHold.isFlat()) return mono;
        if (levelScratch.length != mono.length) levelScratch = new float[mono.length];
        for (int i = 0; i < mono.length; i++) levelScratch[i] = (float) levelHold.process(mono[i]);
        return levelScratch;
    }

    private void trace(long sequence, float[] mono, float sampleRate) {
        tracedSequence = sequence;
        if (excursionModel == null) {
            KindSpec kind = model.kinds().of(acoustics);
            excursionModel = new ConeExcursionModel(sampleRate, kind.driver, kind, samplesCarryRollOff, hold);
        }
        float[] cone = new float[ConeExcursionModel.TRACE_SAMPLES_PER_FRAME];
        float[] back = radiatorTrace != null ? new float[ConeExcursionModel.TRACE_SAMPLES_PER_FRAME] : null;
        excursionModel.trace(mono, cone, back);
        excursionTrace.record(sequence, cone);
        if (back != null) radiatorTrace.record(sequence, back);
    }

    TraceBuffer excursionTrace() {
        return excursionTrace;
    }

    // Null where the kind's box has no passive radiator.
    TraceBuffer radiatorTrace() {
        return radiatorTrace;
    }

    float sampleLevel(double sequence) {
        return levelTrace.sample(sequence);
    }

    float peakLevel(double sequence, int framesBack) {
        return levelTrace.peak(sequence, framesBack);
    }

    synchronized void clear() {
        excursionTrace.clear();
        levelTrace.clear();
        if (radiatorTrace != null) radiatorTrace.clear();
        tracedSequence = Long.MIN_VALUE;
        levelTracedSequence = Long.MIN_VALUE;
        excursionModel = null;
        levelModel = null;
    }
}
