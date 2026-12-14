package com.nachtraben.soundstage.core;

public final class RenderState {
    private final AudioDSP dsp = new AudioDSP();
    private double[] scratch = new double[0];

    AudioDSP dsp() {
        return dsp;
    }

    // Grows once to the frame size; every later frame reuses the same array.
    double[] scratch(int samples) {
        if (scratch.length < samples) scratch = new double[samples];
        return scratch;
    }
}
