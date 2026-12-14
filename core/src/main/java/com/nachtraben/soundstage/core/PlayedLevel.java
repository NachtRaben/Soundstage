package com.nachtraben.soundstage.core;

// How much louder than at 100% a stream driven into its limiter plays between its peaks, power-weighted over seconds
// so loud passages set it; in whole steps at most once a second, so reach built on it moves no faster than a placement.
public final class PlayedLevel {
    public static final double STEP_DB = 0.25;
    // Enough steps for the most the master drives: 200% is 6.02 dB.
    public static final int MAX_STEPS = 25;
    static final int RATE = 48_000;
    static final double SECONDS = 4.0;
    static final int PUBLISH_SAMPLES = RATE;
    // Three quarters of a step either way of the figure held, so a figure on a step's edge does not flip.
    static final double HOLD_STEPS = 0.75;

    private double given;
    private double played;
    private int since;
    private int steps;

    public void reset() {
        given = 0.0;
        played = 0.0;
        since = 0;
        steps = 0;
    }

    // One frame's power as it reached the limiter at 100% and as the limiter let it out, over its samples.
    void frame(double givenPower, double playedPower, int samples) {
        double keep = Math.exp(-samples / (RATE * SECONDS));
        given = given * keep + givenPower;
        played = played * keep + playedPower;
        since = Math.min(since + samples, PUBLISH_SAMPLES);
        if (since < PUBLISH_SAMPLES || !(given > 0.0)) return;
        double at = Math.max(0.0, Math.min(MAX_STEPS, 10.0 * Math.log10(played / given) / STEP_DB));
        if (Math.abs(at - steps) <= HOLD_STEPS) return;
        steps = (int) Math.round(at);
        since = 0;
    }

    public int steps() {
        return steps;
    }

    public static double db(int steps) {
        return steps * STEP_DB;
    }
}
