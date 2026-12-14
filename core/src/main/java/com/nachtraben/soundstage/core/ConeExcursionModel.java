package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.acoustics.model.ConeTravel;
import com.nachtraben.soundstage.core.acoustics.model.Driver;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.dsp.FilterChain;

// A cone's travel as a share of its linear limit, sampled for drawing (ConeTravel holds the law). The hold is the band
// shape the sound model plays to keep the cones within Xmax, so the drawn cone moves as the played one does.
public class ConeExcursionModel {

    public static final int TRACE_SAMPLES_PER_FRAME = 16;

    private final FilterChain travel;
    // A passive radiator's travel per unit of cone area over its own, or null where the box has none.
    private final FilterChain radiator;

    public ConeExcursionModel(float sampleRate, Driver driver, KindSpec kind, boolean samplesCarryRollOff) {
        this(sampleRate, driver, kind, samplesCarryRollOff, FilterChain.FLAT);
    }

    public ConeExcursionModel(float sampleRate, Driver driver, KindSpec kind, boolean samplesCarryRollOff,
                              FilterChain hold) {
        this.travel = hold.then(ConeTravel.filter(kind, driver, sampleRate, samplesCarryRollOff));
        this.radiator = driver.box() == Driver.Box.PASSIVE_RADIATOR
                ? hold.then(ConeTravel.radiatorFilter(kind, driver, sampleRate, samplesCarryRollOff)) : null;
    }

    public boolean hasRadiator() {
        return radiator != null;
    }

    public float[] trace(float[] mono) {
        if (mono.length <= 0) return new float[0];
        float[] trace = new float[TRACE_SAMPLES_PER_FRAME];
        trace(mono, trace, null);
        return trace;
    }

    // The cone's samples into cone, and the radiator's into radiator where it has one and radiator is not null.
    public void trace(float[] mono, float[] cone, float[] radiator) {
        int count = mono.length;
        FilterChain second = radiator != null ? this.radiator : null;
        int written = 0;
        int nextSample = 0;
        for (int i = 0; i < count; i++) {
            double out = travel.process(mono[i]);
            double back = second != null ? second.process(mono[i]) : 0.0;
            if (i == nextSample && written < TRACE_SAMPLES_PER_FRAME) {
                cone[written] = (float) out;
                if (second != null) radiator[written] = (float) back;
                written++;
                nextSample = (written * count) / TRACE_SAMPLES_PER_FRAME;
            }
        }
        float last = written > 0 ? cone[written - 1] : 0.0f;
        float lastBack = written > 0 && second != null ? radiator[written - 1] : 0.0f;
        while (written < TRACE_SAMPLES_PER_FRAME) {
            cone[written] = last;
            if (second != null) radiator[written] = lastBack;
            written++;
        }
    }

    // Steady travel for a full-scale sine of this speaker's own sound at hz, as a share of Xmax.
    public double travelAt(double sampleRate, double hz) {
        return travel.response(sampleRate, hz).magnitude();
    }

    // The same for the passive radiator, per unit of cone area over its own; 0 where the box has none.
    public double radiatorAt(double sampleRate, double hz) {
        return radiator == null ? 0.0 : radiator.response(sampleRate, hz).magnitude();
    }
}
