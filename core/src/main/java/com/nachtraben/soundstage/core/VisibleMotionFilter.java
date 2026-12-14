package com.nachtraben.soundstage.core;

import java.util.concurrent.atomic.AtomicReferenceArray;

// A centred low-pass, so no lag, holding motion past half the frame rate under STOPBAND_DB, where it would draw as a
// slow false motion; from EXACT_FROM_FPS up the cone is drawn exactly, since what is left there reads as motion.
public final class VisibleMotionFilter {

    public static final double SMOOTH_UNTIL_FPS = 90.0;
    public static final double EXACT_FROM_FPS = 110.0;

    private static final double STOPBAND_DB = 34.0;
    // Motion up to this share of the frame rate passes whole; from it to half the frame rate it rolls off.
    private static final double PASS_SHARE = 0.25;
    // Enough frames ahead for the full kernel down to 30 fps; below that the kernel is shortened and cuts lower.
    public static final int LOOKAHEAD_FRAMES = 6;
    private static final int MAX_KERNEL_FPS = (int) EXACT_FROM_FPS;
    private static final int MIN_KERNEL_FPS = 10;
    private static final int MAX_TAPS = LOOKAHEAD_FRAMES * ConeExcursionModel.TRACE_SAMPLES_PER_FRAME;
    private static final double MIN_CUTOFF_HZ = 0.5;

    private static final int PER_FRAME = ConeExcursionModel.TRACE_SAMPLES_PER_FRAME;
    private static final double TAP = 1.0 / PER_FRAME;
    private static final double SECONDS_PER_SEQUENCE = AudibleClock.NANOS_PER_FRAME / 1e9;
    // Kaiser's design rules: a window of length L seconds rolls off over WIDTH / L hertz at this stopband.
    private static final double WIDTH = (STOPBAND_DB - 7.95) / 14.36;
    private static final double BETA = 0.5842 * Math.pow(STOPBAND_DB - 21.0, 0.4) + 0.07886 * (STOPBAND_DB - 21.0);

    // One kernel per whole frame rate and the taps the trace has room for, built once, so a drawn frame allocates none.
    private static final AtomicReferenceArray<double[]> KERNELS =
            new AtomicReferenceArray<>((MAX_KERNEL_FPS + 1) * (MAX_TAPS + 1));

    private VisibleMotionFilter() {}

    // The middle of the roll-off at a frame rate; the full kernel cuts here.
    public static double cutoffHz(double framesPerSecond) {
        return kernelFps(framesPerSecond) * (PASS_SHARE + 0.5) / 2.0;
    }

    public static float excursion(TraceBuffer trace, double audible, double framesPerSecond) {
        if (audible < 0) return 0f;
        float exact = trace.sample(audible);
        if (framesPerSecond >= EXACT_FROM_FPS) return exact;
        double ahead = trace.highestSequence() + 1 - TAP - audible;
        double behind = audible - trace.lowestSequence();
        int room = (int) Math.min(MAX_TAPS, Math.floor(Math.min(ahead, behind) / TAP));
        if (room < 1) return exact;
        double[] weights = kernel(kernelFps(framesPerSecond), room);
        if (weights.length < 2) return exact;
        float smoothed = smooth(trace, audible, weights, exact);
        if (framesPerSecond <= SMOOTH_UNTIL_FPS) return smoothed;
        float exactShare = (float) ((framesPerSecond - SMOOTH_UNTIL_FPS) / (EXACT_FROM_FPS - SMOOTH_UNTIL_FPS));
        return smoothed + (exact - smoothed) * exactShare;
    }

    private static int kernelFps(double framesPerSecond) {
        if (!(framesPerSecond > MIN_KERNEL_FPS)) return MIN_KERNEL_FPS;
        return (int) Math.min(MAX_KERNEL_FPS, Math.round(framesPerSecond));
    }

    // Room past the kernel's own length shares the full kernel.
    private static double[] kernel(int fps, int room) {
        int taps = Math.min(room, wantedTaps(fps));
        int index = fps * (MAX_TAPS + 1) + taps;
        double[] weights = KERNELS.get(index);
        if (weights == null) {
            weights = build(fps, taps);
            KERNELS.set(index, weights);
        }
        return weights;
    }

    private static int wantedTaps(int fps) {
        double wanted = WIDTH / (2.0 * (fps / 2.0 - fps * PASS_SHARE));
        return (int) Math.min(MAX_TAPS, Math.floor(wanted / SECONDS_PER_SEQUENCE / TAP));
    }

    // One side of a Kaiser-windowed sinc, centre first, summing to one over both sides.
    private static double[] build(int fps, int maxTaps) {
        double nyquist = fps / 2.0;
        int taps = Math.min(maxTaps, wantedTaps(fps));
        if (taps < 1) return new double[]{1.0};
        double half = (taps + 1) * TAP * SECONDS_PER_SEQUENCE;
        double cutoff = Math.max(MIN_CUTOFF_HZ, nyquist - WIDTH / (2.0 * half) / 2.0);
        double[] weights = new double[taps + 1];
        double sum = 0.0;
        double norm = besselI0(BETA);
        for (int k = 0; k <= taps; k++) {
            double t = k * TAP * SECONDS_PER_SEQUENCE;
            double x = 2.0 * Math.PI * cutoff * t;
            double sinc = k == 0 ? 1.0 : Math.sin(x) / x;
            double r = t / half;
            weights[k] = sinc * besselI0(BETA * Math.sqrt(1.0 - r * r)) / norm;
            sum += k == 0 ? weights[k] : 2.0 * weights[k];
        }
        for (int k = 0; k <= taps; k++) weights[k] /= sum;
        return weights;
    }

    private static double besselI0(double x) {
        double term = 1.0;
        double sum = 1.0;
        double q = x * x / 4.0;
        for (int n = 1; n < 40 && term > sum * 1e-12; n++) {
            term *= q / ((double) n * n);
            sum += term;
        }
        return sum;
    }

    // The trace convolved with the kernel, walking its frames once; a tap without both its samples is left out.
    private static float smooth(TraceBuffer trace, double audible, double[] weights, float exact) {
        int taps = weights.length - 1;
        double start = audible - taps * TAP;
        long frame = (long) Math.floor(start);
        double within = (start - frame) * PER_FRAME;
        int index = Math.min(PER_FRAME - 1, (int) Math.floor(within));
        double blend = within - index;
        float[] current = trace.frame(frame);
        float[] next = trace.frame(frame + 1);
        double total = 0.0;
        double sum = 0.0;
        for (int k = -taps; k <= taps; k++) {
            float[] after = index + 1 < PER_FRAME ? current : next;
            if (current != null && after != null) {
                double a = current[index];
                double b = after[index + 1 < PER_FRAME ? index + 1 : 0];
                double weight = weights[k < 0 ? -k : k];
                total += weight * (a + (b - a) * blend);
                sum += weight;
            }
            if (++index == PER_FRAME) {
                index = 0;
                frame++;
                current = next;
                next = trace.frame(frame + 1);
            }
        }
        return sum > 0.5 ? (float) (total / sum) : exact;
    }
}
