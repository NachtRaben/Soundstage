package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.dsp.Biquad;

import java.util.Arrays;

// Each region's music level as it plays: LR4 filters at the region corners, power followed slowly and fast, read so
// that pink noise shows its own level in every region.
public final class LiveRegions {
    public static final double SLOW_SECONDS = 1.0;
    public static final double FAST_SECONDS = 0.125;
    // A fresh start reads this many frames: the slow reading's own second, which a start from the first frame's
    // power settles in, at a third of the whole ring's cost on the thread that asks.
    public static final int WARMUP_FRAMES = 50;
    private static final double FLOOR_POWER = 1e-12;

    private final double rate;
    private final Biquad[][][] chain = new Biquad[2][Bands.COUNT][];
    private final double[] share = new double[Bands.COUNT];
    // Left's regions, then right's.
    private final double[] slow = new double[2 * Bands.COUNT];
    private final double[] fast = new double[2 * Bands.COUNT];
    private final Regions regions;
    private double[] work = new double[0];
    private boolean seeded;

    public LiveRegions(Regions regions, double rate) {
        this.regions = regions;
        this.rate = rate;
        for (int b = 0; b < Bands.COUNT; b++) {
            share[b] = passedShare(b);
            for (int c = 0; c < 2; c++) chain[c][b] = stages(b);
        }
    }

    // The part of pink noise (equal power per octave) across the programme's range that region b's filters pass.
    private double passedShare(int band) {
        double low = regions.lowEdgeHz(0);
        double whole = Math.log(regions.highEdgeHz(Bands.COUNT - 1) / low);
        int steps = 4000;
        double step = whole / steps;
        double sum = 0.0;
        for (int i = 0; i < steps; i++) {
            double f = low * Math.exp((i + 0.5) * step);
            double gain = 1.0;
            if (band > 0) gain *= highPower(f / regions.lowEdgeHz(band));
            if (band < Bands.COUNT - 1) gain *= lowPower(f / regions.highEdgeHz(band));
            sum += gain * step;
        }
        return sum / whole;
    }

    private static double lowPower(double x) {
        double d = 1.0 + x * x * x * x;
        return 1.0 / (d * d);
    }

    private static double highPower(double x) {
        double x4 = x * x * x * x;
        double d = 1.0 + x4;
        return x4 * x4 / (d * d);
    }

    private Biquad[] stages(int band) {
        Biquad[] out = new Biquad[4];
        int n = 0;
        if (band > 0) {
            double lo = regions.lowEdgeHz(band);
            out[n++] = Biquad.highPass(rate, lo, Biquad.BUTTERWORTH_Q);
            out[n++] = Biquad.highPass(rate, lo, Biquad.BUTTERWORTH_Q);
        }
        if (band < Bands.COUNT - 1) {
            double hi = regions.highEdgeHz(band);
            out[n++] = Biquad.lowPass(rate, hi, Biquad.BUTTERWORTH_Q);
            out[n++] = Biquad.lowPass(rate, hi, Biquad.BUTTERWORTH_Q);
        }
        return Arrays.copyOf(out, n);
    }

    public Regions regions() {
        return regions;
    }

    // One frame of both channels, in units of full scale.
    public void feed(float[] left, float[] right) {
        int n = left.length;
        if (n == 0) return;
        if (work.length < n) work = new double[n];
        double seconds = n / rate;
        double slowStep = 1.0 - Math.exp(-seconds / SLOW_SECONDS);
        double fastStep = 1.0 - Math.exp(-seconds / FAST_SECONDS);
        for (int b = 0; b < Bands.COUNT; b++) {
            follow(b, power(0, b, left, n), slowStep, fastStep);
            follow(Bands.COUNT + b, power(1, b, right, n), slowStep, fastStep);
        }
        seeded = true;
    }

    private void follow(int at, double power, double slowStep, double fastStep) {
        if (!seeded) {
            slow[at] = power;
            fast[at] = power;
        }
        slow[at] += (power - slow[at]) * slowStep;
        fast[at] += (power - fast[at]) * fastStep;
    }

    private double power(int channel, int band, float[] samples, int n) {
        for (int i = 0; i < n; i++) work[i] = samples[i];
        Biquad[] stages = chain[channel][band];
        for (int s = 0; s < stages.length; s++) stages[s].process(work, 0, n);
        double sum = 0.0;
        for (int i = 0; i < n; i++) sum += work[i] * work[i];
        return sum / n;
    }

    public void reset() {
        seeded = false;
        Arrays.fill(slow, 0.0);
        Arrays.fill(fast, 0.0);
        for (Biquad[][] channel : chain) {
            for (Biquad[] stages : channel) {
                for (Biquad stage : stages) stage.reset();
            }
        }
    }

    // Time passing with no music: the powers fall as they would over silence.
    public void idle(double seconds) {
        double slowKeep = Math.exp(-seconds / SLOW_SECONDS);
        double fastKeep = Math.exp(-seconds / FAST_SECONDS);
        for (int i = 0; i < slow.length; i++) {
            slow[i] *= slowKeep;
            fast[i] *= fastKeep;
        }
    }

    // Each region's level in dB against full scale, slow and fast, both channels' power averaged; negative infinity
    // under a trillionth of full scale.
    public void levelDb(double[] slowOut, double[] fastOut) {
        for (int b = 0; b < Bands.COUNT; b++) {
            slowOut[b] = toDb((slow[b] + slow[Bands.COUNT + b]) * 0.5, share[b]);
            fastOut[b] = toDb((fast[b] + fast[Bands.COUNT + b]) * 0.5, share[b]);
        }
    }

    // The same for each channel: left's regions, then right's, 2 * Bands.COUNT values each.
    public void channelDb(double[] slowOut, double[] fastOut) {
        for (int i = 0; i < slow.length; i++) {
            slowOut[i] = toDb(slow[i], share[i % Bands.COUNT]);
            fastOut[i] = toDb(fast[i], share[i % Bands.COUNT]);
        }
    }

    private static double toDb(double power, double share) {
        return power < FLOOR_POWER ? Double.NEGATIVE_INFINITY : 10.0 * Math.log10(power / share);
    }
}
