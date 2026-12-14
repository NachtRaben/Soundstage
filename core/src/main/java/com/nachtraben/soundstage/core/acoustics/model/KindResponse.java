package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.dsp.Biquad;
import com.nachtraben.soundstage.core.dsp.FilterChain;

import java.util.ArrayList;
import java.util.List;

public final class KindResponse {
    public static final double SAMPLE_RATE = 48_000;

    private KindResponse() {
    }

    public static double db(KindSpec kind, double hz) {
        return kind.responseDb(hz);
    }

    public static FilterChain filters(KindSpec kind, double rate, boolean highPass, boolean characterPeaks) {
        List<Biquad> stages = new ArrayList<>();
        if (highPass) addHighPass(stages, kind, rate);
        if (characterPeaks) {
            for (double[] peak : kind.peaks) {
                stages.add(Biquad.peak(rate, peak[0], peak[1], peak[2]));
            }
        }
        if (kind.lpHz > 0.0) stages.add(Biquad.lowPass(rate, kind.lpHz, 0.7071));
        return new FilterChain(stages.toArray(new Biquad[0]));
    }

    // The kind's own high-pass alone: its box's roll-off.
    public static FilterChain highPass(KindSpec kind, double rate) {
        List<Biquad> stages = new ArrayList<>();
        addHighPass(stages, kind, rate);
        return new FilterChain(stages.toArray(new Biquad[0]));
    }

    private static void addHighPass(List<Biquad> stages, KindSpec kind, double rate) {
        if (kind.hpQ > 0.0) {
            stages.add(Biquad.highPass(rate, kind.hpHz, kind.hpQ));
        } else {
            stages.add(Biquad.highPass(rate, kind.hpHz, 0.5412));
            stages.add(Biquad.highPass(rate, kind.hpHz, 1.3066));
        }
    }

    // The chain's power at every region grid point.
    static double[] gridPower(KindSpec kind, Regions regions, boolean highPass, boolean characterPeaks) {
        return gridPower(filters(kind, SAMPLE_RATE, highPass, characterPeaks), regions);
    }

    static double[] gridPower(FilterChain chain, Regions regions) {
        double[] out = new double[Bands.COUNT * Regions.GRID];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < Regions.GRID; i++) {
                double db = chain.response(SAMPLE_RATE, regions.gridHz(b, i)).decibels();
                out[b * Regions.GRID + i] = Math.pow(10.0, db / 10.0);
            }
        }
        return out;
    }
}
