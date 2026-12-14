package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.PcmHandoff;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.dsp.Biquad;
import com.nachtraben.soundstage.core.dsp.FilterChain;

import java.nio.ByteBuffer;
import java.util.Arrays;

// The acoustic model's per-region shape on one stream's samples: a gain at 1 kHz and three direct boundary shelves.
// The planner hands over an immutable Target; the stream glides to it with no solver and no per-frame allocation.
public final class BandEq {
    public static final double RATE = 48000.0;
    public static final int GLIDE_SAMPLES = AirFilter.GLIDE_SAMPLES;

    static final int SECTIONS = 3;
    static final int COEFFS = 5;
    static final boolean[] HIGH_SHELF = {false, false, true};
    static final int ALL_SHELVES = (1 << SECTIONS) - 1;
    static final int POWER_TERMS = 6;
    static final int TERMS = Regions.TERMS;

    // What one stream is to play: the targets per region in dB, the gain and three boundary shelves, and what they
    // play each region at.
    public static final class Target {
        public static final Target FLAT = new Target(new double[Bands.COUNT], identity(), 1.0, true, 2, ALL_SHELVES,
                new double[Bands.COUNT], new double[SECTIONS + 1], null, null);

        final double[] wantDb;
        final double[] coefficients;
        final double gain;
        final boolean flat;
        // The region whose target is the gain, and the shelves a crossover's passband leaves in place, a bit each.
        final int anchor;
        final int shelves;
        final double[] levelDb;
        // The gain and each shelf's in dB, where the next fit starts.
        final double[] settingsDb;
        // Per region, its response at the region's level as a + b u (Regions.place), each complex: its phase and tilt
        // as voices summed sample by sample see them, fitted when first read, so a shape never played is never fitted.
        private double[] terms;
        private final EqShape shape;
        private final double[] shares;

        Target(double[] wantDb, double[] coefficients, double gain, boolean flat, int anchor, int shelves,
               double[] levelDb, double[] settingsDb, EqShape shape, double[] shares) {
            this.wantDb = wantDb;
            this.coefficients = coefficients;
            this.gain = gain;
            this.flat = flat;
            this.anchor = anchor;
            this.shelves = shelves;
            this.levelDb = levelDb;
            this.settingsDb = settingsDb;
            this.shape = shape;
            this.shares = shares;
            this.terms = shape == null ? level() : null;
        }

        // A region's response term: 0 and 1 are a's real and imaginary parts, 2 and 3 b's.
        public double term(int band, int part) {
            return terms()[band * TERMS + part];
        }

        // A region's four terms into out at `at`.
        public void terms(int band, double[] out, int at) {
            System.arraycopy(terms(), band * TERMS, out, at, TERMS);
        }

        private double[] terms() {
            if (terms == null) terms = shape.terms(this, shares);
            return terms;
        }

        public double wantDb(int band) {
            return wantDb[band];
        }

        // The region's level as played, in dB: the band shape's power averaged under the voice's chain (EqShape); NaN
        // where the voice plays nothing.
        public double levelDb(int band) {
            return levelDb[band];
        }

        public boolean silent() {
            return gain == 0.0;
        }

        // The shape as filter sections at RATE, its gain in the first, for what follows the played samples.
        public FilterChain chain() {
            if (flat && gain == 1.0) return FilterChain.FLAT;
            Biquad[] stages = new Biquad[SECTIONS];
            for (int k = 0; k < SECTIONS; k++) {
                int o = k * COEFFS;
                double g = k == 0 ? gain : 1.0;
                stages[k] = new Biquad(coefficients[o] * g, coefficients[o + 1] * g, coefficients[o + 2] * g, 1.0,
                        coefficients[o + 3], coefficients[o + 4]);
            }
            return new FilterChain(stages);
        }

        // What it plays a region at against its own target there, from a passband's want of a shelf or a clamped
        // shelf, and not from the step a held target lets its targets move first.
        public double missDb(int band) {
            return silent() ? 0.0 : levelDb[band] - wantDb[band];
        }
    }

    private final double[] now = new double[SECTIONS * COEFFS];
    private final double[] step = new double[SECTIONS * COEFFS];
    // Section k reads its inputs at 2k and 2k + 1, and its outputs, the next section's inputs, at 2k + 2 and 2k + 3.
    private final double[] history = new double[2 * SECTIONS + 2];
    private double gainNow = 1.0;
    private double targetGain = 1.0;
    private double gainStep;
    private int coefGlideLeft;
    private int gainGlideLeft;
    private Target playing;

    public BandEq() {
        System.arraycopy(Target.FLAT.coefficients, 0, now, 0, now.length);
    }

    // What a buffer's samples need once begin has taken the target: nothing more, or a gain, or the whole filter.
    static final int DONE = 0;
    static final int GAIN = 1;
    static final int FILTER = 2;

    // Once per read, before step: a stream's first read starts at its target with no glide. extraGain is the gain
    // above full scale, which a 16-bit stream has no room for, so it plays at 1 there.
    int begin(ByteBuffer pcm, PcmHandoff handoff, int samples, Target target, double extraGain) {
        Target t = target != null ? target : Target.FLAT;
        double extra = handoff.isFloat32() && Double.isFinite(extraGain) && extraGain >= 0.0 ? extraGain : 1.0;
        double wantGain = t.gain * extra;
        if (t != playing || wantGain != targetGain) retarget(t, wantGain);
        if (coefGlideLeft == 0 && gainGlideLeft == 0 && t.flat && gainNow == 1.0) {
            AirFilter.keepHistory(pcm, handoff, samples, history);
            return DONE;
        }
        if (coefGlideLeft == 0 && gainGlideLeft == 0 && targetGain == 0.0) {
            silence(pcm, handoff, samples);
            return DONE;
        }
        if (coefGlideLeft == 0 && t.flat) {
            AirFilter.keepHistory(pcm, handoff, samples, history);
            return GAIN;
        }
        return FILTER;
    }

    // One sample through what begin said the buffer needs, GAIN or FILTER.
    double step(int pass, double x) {
        if (pass == GAIN) {
            double y = x * gainNow;
            if (gainGlideLeft > 0) glideGain();
            return y;
        }
        double y = filter(x) * gainNow;
        if (coefGlideLeft > 0) glideCoefficients();
        if (gainGlideLeft > 0) glideGain();
        return y;
    }

    void end(int pass) {
        if (pass == FILTER) AirFilter.settle(history);
    }

    private double filter(double in) {
        double[] c = now;
        double[] s = history;
        double x = in;
        for (int k = 0; k < SECTIONS; k++) {
            int o = k * COEFFS;
            int h = 2 * k;
            double y = c[o] * x + c[o + 1] * s[h] + c[o + 2] * s[h + 1] - c[o + 3] * s[h + 2] - c[o + 4] * s[h + 3];
            s[h + 1] = s[h];
            s[h] = x;
            x = y;
        }
        s[2 * SECTIONS + 1] = s[2 * SECTIONS];
        s[2 * SECTIONS] = x;
        return x;
    }

    private void retarget(Target t, double wantGain) {
        if (playing == null) {
            playing = t;
            targetGain = wantGain;
            System.arraycopy(t.coefficients, 0, now, 0, now.length);
            gainNow = wantGain;
            coefGlideLeft = 0;
            gainGlideLeft = 0;
            return;
        }
        if (t != playing) {
            playing = t;
            for (int k = 0; k < now.length; k++) step[k] = (t.coefficients[k] - now[k]) / GLIDE_SAMPLES;
            coefGlideLeft = GLIDE_SAMPLES;
        }
        if (wantGain != targetGain) {
            targetGain = wantGain;
            gainStep = (wantGain - gainNow) / GLIDE_SAMPLES;
            gainGlideLeft = GLIDE_SAMPLES;
        }
    }

    // Each section's denominators lie in the convex set of stable ones, so every point on the way is stable too.
    private void glideCoefficients() {
        if (--coefGlideLeft == 0) {
            System.arraycopy(playing.coefficients, 0, now, 0, now.length);
            return;
        }
        for (int k = 0; k < now.length; k++) now[k] += step[k];
    }

    private void glideGain() {
        if (--gainGlideLeft == 0) {
            gainNow = targetGain;
            return;
        }
        gainNow += gainStep;
    }

    // A silent voice writes zeros, and its filter starts again from rest when it is heard once more.
    private void silence(ByteBuffer pcm, PcmHandoff handoff, int samples) {
        int at = pcm.position();
        int size = handoff.bytesPerSample();
        for (int i = 0; i < samples; i++, at += size) AirFilter.write(pcm, handoff, at, 0.0);
        Arrays.fill(history, 0.0);
    }

    // A second-order shelf (RBJ, slope 1), normalised so a0 is 1.
    static void shelf(boolean high, double cornerHz, double gainDb, double[] c, int at) {
        double a = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * cornerHz / RATE;
        double cos = Math.cos(w0);
        double root = 2.0 * Math.sqrt(a) * Math.sin(w0) / 2.0 * Math.sqrt(2.0);
        double sign = high ? -1.0 : 1.0;
        double b0 = a * ((a + 1) - sign * (a - 1) * cos + root);
        double b1 = sign * 2 * a * ((a - 1) - sign * (a + 1) * cos);
        double b2 = a * ((a + 1) - sign * (a - 1) * cos - root);
        double a0 = (a + 1) + sign * (a - 1) * cos + root;
        double a1 = -sign * 2 * ((a - 1) + sign * (a + 1) * cos);
        double a2 = (a + 1) + sign * (a - 1) * cos - root;
        c[at] = b0 / a0;
        c[at + 1] = b1 / a0;
        c[at + 2] = b2 / a0;
        c[at + 3] = a1 / a0;
        c[at + 4] = a2 / a0;
    }

    // Total response of a Target (broadband gain plus all three shelves) at frequency hz, in dB.
    static double responseDb(Target t, double hz) {
        if (t.silent()) return Double.NEGATIVE_INFINITY;
        double w = 2.0 * Math.PI * hz / RATE;
        double c1 = Math.cos(w);
        double c2 = Math.cos(2.0 * w);
        double[] terms = new double[POWER_TERMS];
        double power = 1.0;
        for (int k = 0; k < SECTIONS; k++) {
            powerTerms(t.coefficients, k * COEFFS, terms, 0);
            power *= sectionPower(terms, 0, c1, c2);
        }
        return 20.0 * Math.log10(t.gain) + 10.0 * Math.log10(power);
    }

    // A section's power gain as two cosine series, numerator over denominator: a + b cos w + c cos 2w each.
    static void powerTerms(double[] c, int o, double[] terms, int at) {
        double b0 = c[o];
        double b1 = c[o + 1];
        double b2 = c[o + 2];
        double a1 = c[o + 3];
        double a2 = c[o + 4];
        terms[at] = b0 * b0 + b1 * b1 + b2 * b2;
        terms[at + 1] = 2.0 * (b0 * b1 + b1 * b2);
        terms[at + 2] = 2.0 * b0 * b2;
        terms[at + 3] = 1.0 + a1 * a1 + a2 * a2;
        terms[at + 4] = 2.0 * (a1 + a1 * a2);
        terms[at + 5] = 2.0 * a2;
    }

    // One section's power gain at the frequency whose cos w and cos 2w are given, from its terms.
    static double sectionPower(double[] terms, int at, double c1, double c2) {
        return (terms[at] + terms[at + 1] * c1 + terms[at + 2] * c2)
                / (terms[at + 3] + terms[at + 4] * c1 + terms[at + 5] * c2);
    }

    // The response at frequency hz, complex, into out[0] and out[1]: the voices' render sums it.
    static void response(Target t, double hz, double[] out) {
        double w = 2.0 * Math.PI * hz / RATE;
        out[0] = t.gain;
        out[1] = 0.0;
        double c1 = Math.cos(w);
        double s1 = Math.sin(w);
        double c2 = Math.cos(2.0 * w);
        double s2 = Math.sin(2.0 * w);
        for (int k = 0; k < SECTIONS; k++) sectionTimes(t.coefficients, k * COEFFS, c1, s1, c2, s2, out);
    }

    // Multiplies the complex value in out by one section's response at the frequency whose cos w, sin w, cos 2w and
    // sin 2w are given.
    static void sectionTimes(double[] c, int o, double c1, double s1, double c2, double s2, double[] out) {
        double nr = c[o] + c[o + 1] * c1 + c[o + 2] * c2;
        double ni = -c[o + 1] * s1 - c[o + 2] * s2;
        double dr = 1.0 + c[o + 3] * c1 + c[o + 4] * c2;
        double di = -c[o + 3] * s1 - c[o + 4] * s2;
        double d = dr * dr + di * di;
        double qr = (nr * dr + ni * di) / d;
        double qi = (ni * dr - nr * di) / d;
        double re = out[0] * qr - out[1] * qi;
        out[1] = out[0] * qi + out[1] * qr;
        out[0] = re;
    }

    // Every region's terms for a response that is its level throughout: a 1, b 0.
    static double[] level() {
        double[] terms = new double[Bands.COUNT * TERMS];
        for (int b = 0; b < Bands.COUNT; b++) terms[b * TERMS] = 1.0;
        return terms;
    }

    static double[] identity() {
        double[] c = new double[SECTIONS * COEFFS];
        for (int k = 0; k < SECTIONS; k++) c[k * COEFFS] = 1.0;
        return c;
    }
}
