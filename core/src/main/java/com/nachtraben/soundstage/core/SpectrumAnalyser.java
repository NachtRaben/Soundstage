package com.nachtraben.soundstage.core;

import java.util.Arrays;

public final class SpectrumAnalyser {

    public static final int FFT_SIZE = 8192;
    public static final double MIN_HZ = 20.0;
    public static final double MAX_HZ = 20_000.0;
    static final double MINIMUM_DB = -200.0;
    static final double ATTACK_SECONDS = 0.0;
    static final double DECAY_SECONDS = 0.005;
    static final double LOW_PERCENTILE = 0.1;
    static final double TOP_HEADROOM_DB = 3.0;
    static final double TOP_RELEASE_SECONDS = 2.0;
    static final double BOTTOM_SECONDS = 1.5;
    static final double FLOOR_DB = -90.0;
    static final double CEILING_DB = 0.0;
    static final double MIN_SPAN_DB = 30.0;

    private final int sampleRate;
    private final double[] window = new double[FFT_SIZE];
    private final double powerScale;
    private final double binHz;
    private final double[] re = new double[FFT_SIZE];
    private final double[] im = new double[FFT_SIZE];
    private final double[] smoothed = new double[FFT_SIZE / 2 + 1];
    private final double[] cumulative = new double[FFT_SIZE / 2 + 1];
    private final Bands bands;
    private boolean primed;

    public SpectrumAnalyser(int sampleRate, int bandCount) {
        this.sampleRate = sampleRate;
        double sumOfSquares = 0.0;
        for (int i = 0; i < FFT_SIZE; i++) {
            window[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / FFT_SIZE);
            sumOfSquares += window[i] * window[i];
        }
        powerScale = 1.0 / (FFT_SIZE * sumOfSquares);
        binHz = (double) sampleRate / FFT_SIZE;
        bands = new Bands(bandCount);
    }

    // Another set of bands over the same range, measured from the sound each update has already transformed.
    public Bands bands(int count) {
        return new Bands(count);
    }

    public double[] update(float[] mono, double dtSeconds) {
        return update(mono, mono, dtSeconds);
    }

    // The two channels' power averaged, so sound opposite in left and right shows as the speakers play it.
    // One transform carries both: left as the real part, right as the imaginary.
    public double[] update(float[] left, float[] right, double dtSeconds) {
        if (left.length != FFT_SIZE || right.length != FFT_SIZE) {
            throw new IllegalArgumentException("expected " + FFT_SIZE + " samples, got " + left.length + " and "
                    + right.length);
        }
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = left[i] * window[i];
            im[i] = right[i] * window[i];
        }
        fft(re, im);
        double attack = coefficient(dtSeconds, ATTACK_SECONDS), decay = coefficient(dtSeconds, DECAY_SECONDS);
        for (int k = 0; k < smoothed.length; k++) {
            int mirror = (FFT_SIZE - k) & (FFT_SIZE - 1);
            double both = re[k] * re[k] + im[k] * im[k] + re[mirror] * re[mirror] + im[mirror] * im[mirror];
            double power = both * 0.25 * powerScale;
            if (k != 0 && k != FFT_SIZE / 2) power *= 2;
            if (!primed) {
                smoothed[k] = power;
            } else {
                double keep = power > smoothed[k] ? attack : decay;
                smoothed[k] = power + keep * (smoothed[k] - power);
            }
        }
        primed = true;
        cumulative[0] = 0.0;
        for (int k = 1; k < smoothed.length; k++) {
            cumulative[k] = cumulative[k - 1] + 0.5 * (smoothed[k - 1] + smoothed[k]);
        }
        return bands.measure(dtSeconds);
    }

    private double integralTo(double hz) {
        double x = Math.max(0.0, Math.min(smoothed.length - 1, hz / binHz));
        int k = (int) Math.floor(x);
        if (k >= smoothed.length - 1) return cumulative[smoothed.length - 1];
        double t = x - k;
        double densityAtX = smoothed[k] + t * (smoothed[k + 1] - smoothed[k]);
        return cumulative[k] + 0.5 * (smoothed[k] + densityAtX) * t;
    }

    // One set of bands spaced evenly in pitch, each set keeping its own range: what its loudest and quietest bands
    // have reached lately.
    public final class Bands {
        private final double[] edgesHz;
        private final double[] levelsDb;
        private final double[] heights;
        private final double[] sorted;
        private double high = Double.NaN;
        private double low;

        private Bands(int count) {
            if (count < 1) throw new IllegalArgumentException("a set needs at least one band, not " + count);
            edgesHz = new double[count + 1];
            double logMin = Math.log(MIN_HZ), logMax = Math.log(Math.min(MAX_HZ, sampleRate / 2.0));
            for (int b = 0; b <= count; b++) edgesHz[b] = Math.exp(logMin + (logMax - logMin) * b / count);
            levelsDb = new double[count];
            heights = new double[count];
            sorted = new double[count];
        }

        public int count() {
            return heights.length;
        }

        // A band's level at the last measure, in dB against a full-scale sine.
        public double levelDb(int band) {
            return levelsDb[band];
        }

        // The heights from 0 to 1 of the sound the last update transformed, in an array refilled by the next call.
        public double[] measure(double dtSeconds) {
            for (int b = 0; b < levelsDb.length; b++) {
                double lo = edgesHz[b], hi = edgesHz[b + 1];
                // Power within the band's own width, narrower than a bin or not, so pink noise reads flat.
                double power = integralTo(hi) - integralTo(lo);
                levelsDb[b] = power > 0.0 ? Math.max(MINIMUM_DB, 10.0 * Math.log10(2.0 * power)) : MINIMUM_DB;
            }
            scale(dtSeconds);
            return heights;
        }

        // Every height at 0, for a step with nothing heard; the range is kept for when sound returns.
        public double[] rest() {
            Arrays.fill(heights, 0.0);
            return heights;
        }

        private void scale(double dtSeconds) {
            System.arraycopy(levelsDb, 0, sorted, 0, levelsDb.length);
            Arrays.sort(sorted);
            double frameLow = clamp(sorted[(int) Math.floor(LOW_PERCENTILE * (sorted.length - 1))], FLOOR_DB,
                    CEILING_DB);
            double frameHigh = clamp(sorted[sorted.length - 1] + TOP_HEADROOM_DB, FLOOR_DB, CEILING_DB);
            if (Double.isNaN(high)) {
                high = frameHigh;
                low = frameLow;
            } else {
                double keepHigh = coefficient(dtSeconds, TOP_RELEASE_SECONDS);
                double keepLow = coefficient(dtSeconds, BOTTOM_SECONDS);
                high = Math.max(frameHigh, frameHigh + keepHigh * (high - frameHigh));
                low = frameLow + keepLow * (low - frameLow);
            }
            double rangeHigh = clamp(high, FLOOR_DB + MIN_SPAN_DB, CEILING_DB);
            double rangeLow = Math.max(FLOOR_DB, Math.min(low, rangeHigh - MIN_SPAN_DB));
            double span = rangeHigh - rangeLow;
            for (int b = 0; b < heights.length; b++) {
                heights[b] = clamp((levelsDb[b] - rangeLow) / span, 0.0, 1.0);
            }
        }
    }

    // In place, radix 2, over the window.
    private static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double tr = re[i];
                re[i] = re[j];
                re[j] = tr;
                double ti = im[i];
                im[i] = im[j];
                im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int start = 0; start < n; start += len) {
                double curWr = 1.0, curWi = 0.0;
                int half = len / 2;
                for (int k = 0; k < half; k++) {
                    int a = start + k;
                    int b = start + k + half;
                    double ur = re[a], ui = im[a];
                    double vr = re[b] * curWr - im[b] * curWi;
                    double vi = re[b] * curWi + im[b] * curWr;
                    re[a] = ur + vr;
                    im[a] = ui + vi;
                    re[b] = ur - vr;
                    im[b] = ui - vi;
                    double nextWr = curWr * wr - curWi * wi;
                    double nextWi = curWr * wi + curWi * wr;
                    curWr = nextWr;
                    curWi = nextWi;
                }
            }
        }
    }

    private static double coefficient(double dtSeconds, double seconds) {
        return seconds <= 0.0 ? 0.0 : Math.exp(-Math.max(0.0, dtSeconds) / seconds);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
