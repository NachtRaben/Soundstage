package com.nachtraben.soundstage.core.dsp;

public final class Biquad {

    public static final double BUTTERWORTH_Q = Math.sqrt(0.5);

    private final double b0;
    private final double b1;
    private final double b2;
    private final double a1;
    private final double a2;
    private double z1;
    private double z2;

    public Biquad(double b0, double b1, double b2, double a0, double a1, double a2) {
        this.b0 = b0 / a0;
        this.b1 = b1 / a0;
        this.b2 = b2 / a0;
        this.a1 = a1 / a0;
        this.a2 = a2 / a0;
    }

    public static Biquad lowPass(double rate, double freq, double q) {
        Shape s = new Shape(rate, freq, q);
        return new Biquad((1 - s.cos) / 2, 1 - s.cos, (1 - s.cos) / 2, 1 + s.alpha, -2 * s.cos, 1 - s.alpha);
    }

    public static Biquad highPass(double rate, double freq, double q) {
        Shape s = new Shape(rate, freq, q);
        return new Biquad((1 + s.cos) / 2, -(1 + s.cos), (1 + s.cos) / 2, 1 + s.alpha, -2 * s.cos, 1 - s.alpha);
    }

    public static Biquad peak(double rate, double freq, double q, double gainDb) {
        Shape s = new Shape(rate, freq, q);
        double a = Math.pow(10, gainDb / 40);
        return new Biquad(1 + s.alpha * a, -2 * s.cos, 1 - s.alpha * a,
                1 + s.alpha / a, -2 * s.cos, 1 - s.alpha / a);
    }

    public Biquad copy() {
        return new Biquad(b0, b1, b2, 1, a1, a2);
    }

    public void reset() {
        z1 = 0;
        z2 = 0;
    }

    public double process(double in) {
        double out = b0 * in + z1;
        z1 = b1 * in - a1 * out + z2;
        z2 = b2 * in - a2 * out;
        return out;
    }

    public void process(double[] buffer, int offset, int length) {
        double s1 = z1;
        double s2 = z2;
        for (int i = offset, end = offset + length; i < end; i++) {
            double in = buffer[i];
            double out = b0 * in + s1;
            s1 = b1 * in - a1 * out + s2;
            s2 = b2 * in - a2 * out;
            buffer[i] = out;
        }
        z1 = s1;
        z2 = s2;
    }

    public Complex response(double rate, double freq) {
        double w = 2 * Math.PI * freq / rate;
        Complex z1 = Complex.polar(1, -w);
        Complex z2 = Complex.polar(1, -2 * w);
        Complex numerator = new Complex(b0, 0).plus(z1.times(b1)).plus(z2.times(b2));
        Complex denominator = new Complex(1, 0).plus(z1.times(a1)).plus(z2.times(a2));
        return numerator.dividedBy(denominator);
    }

    private static final class Shape {
        final double cos;
        final double alpha;

        Shape(double rate, double freq, double q) {
            double w = 2 * Math.PI * freq / rate;
            cos = Math.cos(w);
            alpha = Math.sin(w) / (2 * q);
        }
    }
}
