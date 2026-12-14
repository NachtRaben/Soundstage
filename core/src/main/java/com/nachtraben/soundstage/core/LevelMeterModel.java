package com.nachtraben.soundstage.core;

public class LevelMeterModel {

    private static final double WINDOW_SECONDS = 0.005;

    private static final double ATTACK_SECONDS = 0.003;
    private static final double DECAY_SECONDS = 0.100;

    private static final double FLOOR_DB = -32.0;

    private final double windowCoeff;
    private final double attackCoeff;
    private final double decayCoeff;

    private double meanSquare = 0.0;
    private double envelope = 0.0;

    public LevelMeterModel(float sampleRate) {
        this.windowCoeff = poleFor(WINDOW_SECONDS, sampleRate);
        this.attackCoeff = poleFor(ATTACK_SECONDS, sampleRate);
        this.decayCoeff = poleFor(DECAY_SECONDS, sampleRate);
    }

    private static double poleFor(double tau, float sampleRate) {
        return Math.exp(-1.0 / Math.max(1.0, tau * sampleRate));
    }

    public float[] trace(float[] mono, float gain) {
        int count = mono.length;
        if (count <= 0) {
            return new float[0];
        }

        double scale = SpeakerOutput.safeGain(gain);
        float[] trace = new float[ConeExcursionModel.TRACE_SAMPLES_PER_FRAME];
        int written = 0;
        int nextSample = 0;

        // The envelope moves every sample; its decibels are worked out only for the points kept.
        for (int i = 0; i < count; i++) {
            advance(mono[i] * scale);
            if (i == nextSample && written < ConeExcursionModel.TRACE_SAMPLES_PER_FRAME) {
                trace[written++] = display();
                nextSample = (written * count) / ConeExcursionModel.TRACE_SAMPLES_PER_FRAME;
            }
        }

        fillTail(trace, written);
        return trace;
    }

    private void advance(double in) {
        double square = in * in;
        meanSquare = square + windowCoeff * (meanSquare - square);
        double rms = Math.sqrt(meanSquare);

        double coeff = rms > envelope ? attackCoeff : decayCoeff;
        envelope = rms + coeff * (envelope - rms);
    }

    private static void fillTail(float[] trace, int written) {
        float last = written > 0 ? trace[written - 1] : 0.0f;
        while (written < ConeExcursionModel.TRACE_SAMPLES_PER_FRAME) {
            trace[written++] = last;
        }
    }

    private float display() {
        if (envelope <= 1.0e-6) {
            return 0.0f;
        }

        double db = 20.0 * Math.log10(envelope);
        double scaled = (db - FLOOR_DB) / -FLOOR_DB;

        if (scaled <= 0.0) {
            return 0.0f;
        }
        return scaled >= 1.0 ? 1.0f : (float) scaled;
    }
}
