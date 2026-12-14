package com.nachtraben.soundstage.core.acoustics.model;

public final class Smooth {
    private Smooth() {
    }

    // Smoothstep of u clamped to 0..1.
    public static double step(double u) {
        double c = u < 0.0 ? 0.0 : (u > 1.0 ? 1.0 : u);
        return c * c * (3.0 - 2.0 * c);
    }
}
