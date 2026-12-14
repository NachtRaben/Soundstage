package com.nachtraben.soundstage.core.dsp;

public final class Crossover {

    public static final double HOME_THEATRE_HZ = 80.0;

    private Crossover() {
    }

    public static FilterChain lowPass(double rate, double freq) {
        return new FilterChain(
                Biquad.lowPass(rate, freq, Biquad.BUTTERWORTH_Q),
                Biquad.lowPass(rate, freq, Biquad.BUTTERWORTH_Q));
    }

    public static FilterChain highPass(double rate, double freq) {
        return new FilterChain(
                Biquad.highPass(rate, freq, Biquad.BUTTERWORTH_Q),
                Biquad.highPass(rate, freq, Biquad.BUTTERWORTH_Q));
    }
}
