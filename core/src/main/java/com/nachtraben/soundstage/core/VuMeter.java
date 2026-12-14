package com.nachtraben.soundstage.core;

import java.util.Arrays;

// A VU needle on the rectified signal: 99% of a step in 300 ms, 1.25% overshoot, falling back alike, full scale +3 VU.
// Driven a block of samples at a time on the audio's clock, so the frame rate never changes where it stands.
public final class VuMeter {
    // A sine whose peaks are at this level reads 0 VU: a loud modern master at full volume swings about 0 VU and seldom
    // pins, as an output meter on an amplifier would show it.
    public static final double REFERENCE_DBFS = -6.0;
    public static final double FULL_SCALE_VU = 3.0;
    public static final int POINTS_PER_FRAME = ConeExcursionModel.TRACE_SAMPLES_PER_FRAME;
    static final double SAMPLE_RATE = 48_000.0;

    // A second-order movement: damping from the 1.25% overshoot, natural frequency from 99% at 300 ms (about 2.15 Hz).
    static final double DAMPING = 0.8127;
    static final double NATURAL_RADIANS = 13.512;

    // The rectified average at full deflection: a sine's peak times 2/pi, lifted to +3 VU.
    private static final double FULL_SCALE_AVERAGE = Math.pow(10.0, REFERENCE_DBFS / 20.0) * 2.0 / Math.PI
            * Math.pow(10.0, FULL_SCALE_VU / 20.0);

    private final double[] step = new double[4];
    private final double[] free = new double[4];
    private int stepSamples;
    private double position;
    private double speed;

    // One frame of interleaved little-endian 16-bit stereo, the given channel: where the needle stands at the end of
    // each of POINTS_PER_FRAME blocks, as a share of full deflection.
    public float[] trace(byte[] stereo, int channel) {
        int samples = stereo.length / 4;
        int block = samples / POINTS_PER_FRAME;
        float[] out = new float[POINTS_PER_FRAME];
        if (block <= 0) {
            fall(samples / SAMPLE_RATE);
            Arrays.fill(out, deflection());
            return out;
        }
        if (block != stepSamples) {
            stepSamples = block;
            transition(block / SAMPLE_RATE, step);
        }
        int at = channel * 2;
        for (int p = 0; p < POINTS_PER_FRAME; p++) {
            long sum = 0;
            for (int i = 0; i < block; i++, at += 4) {
                int sample = (short) ((stereo[at] & 0xFF) | (stereo[at + 1] << 8));
                sum += Math.abs(sample);
            }
            move(sum / (block * 32768.0), step);
            out[p] = deflection();
        }
        return out;
    }

    // Time with no signal at all: the needle falls back on its own ballistics.
    public void fall(double seconds) {
        if (seconds <= 0.0) return;
        transition(seconds, free);
        move(0.0, free);
    }

    // Where the needle stands now, from 0 at rest to 1 at +3 VU; it rests on its stop at either end.
    public float deflection() {
        double share = position / FULL_SCALE_AVERAGE;
        return share <= 0.0 ? 0f : share >= 1.0 ? 1f : (float) share;
    }

    // The movement over a step with the drive held: the exact solution of the damped oscillator about the drive.
    private void move(double drive, double[] phi) {
        double offset = position - drive;
        double nextSpeed = phi[2] * offset + phi[3] * speed;
        position = drive + phi[0] * offset + phi[1] * speed;
        speed = nextSpeed;
    }

    private static void transition(double seconds, double[] phi) {
        double sigma = DAMPING * NATURAL_RADIANS;
        double damped = NATURAL_RADIANS * Math.sqrt(1.0 - DAMPING * DAMPING);
        double decay = Math.exp(-sigma * seconds);
        double cos = Math.cos(damped * seconds), sin = Math.sin(damped * seconds);
        phi[0] = decay * (cos + sigma / damped * sin);
        phi[1] = decay * sin / damped;
        phi[2] = -NATURAL_RADIANS * NATURAL_RADIANS * decay * sin / damped;
        phi[3] = decay * (cos - sigma / damped * sin);
    }
}
