package com.nachtraben.soundstage.core.dsp;

public record Complex(double re, double im) {

    public static Complex polar(double magnitude, double angle) {
        return new Complex(magnitude * Math.cos(angle), magnitude * Math.sin(angle));
    }

    public Complex plus(Complex other) {
        return new Complex(re + other.re, im + other.im);
    }

    public Complex times(double factor) {
        return new Complex(re * factor, im * factor);
    }

    public Complex times(Complex other) {
        return new Complex(re * other.re - im * other.im, re * other.im + im * other.re);
    }

    public Complex dividedBy(Complex other) {
        double d = other.re * other.re + other.im * other.im;
        return new Complex((re * other.re + im * other.im) / d, (im * other.re - re * other.im) / d);
    }

    public double magnitude() {
        return Math.hypot(re, im);
    }

    public double decibels() {
        return 20 * Math.log10(Math.max(magnitude(), 1e-12));
    }
}
