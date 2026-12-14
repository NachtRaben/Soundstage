package com.nachtraben.soundstage.core;

public final class PeakEnvelope {
    static final int HOLD_SAMPLES = 48_000 * 80 / 1000;
    static final double RELEASE_SECONDS = 0.4;

    private final double releasePerSample = Math.exp(-1.0 / (48_000 * RELEASE_SECONDS));
    private double envelope;
    private int held;

    public void reset() {
        envelope = 0;
        held = 0;
    }

    // Takes one sample's level as a fraction of full scale and returns the envelope after it.
    public double follow(double level) {
        // A NaN or infinite level would stick in the envelope for good.
        if (!Double.isFinite(level)) level = 0;
        if (level >= envelope) {
            envelope = level;
            held = HOLD_SAMPLES;
        } else if (held > 0) {
            held--;
        } else {
            envelope = Math.max(level, envelope * releasePerSample);
        }
        return envelope;
    }

    // The multiply comes before the divide, as the limiter always did it: the order decides the last bit.
    public static double limited(double gain, double envelope, double ceiling) {
        return envelope > ceiling ? gain * ceiling / envelope : gain;
    }
}
