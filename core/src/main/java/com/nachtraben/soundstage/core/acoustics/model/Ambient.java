package com.nachtraben.soundstage.core.acoustics.model;

// The listener's surroundings, each 0..1: night, rain, thunder on top of rain, and sky exposure (0 under any roof).
public record Ambient(double night, double rain, double thunder, double exposure) {
    private static final double NIGHT_STEPS = 64.0;
    public static final Ambient CLEAR_DAY = new Ambient(0, 0, 0, 1);
    public static final Ambient CLEAR_NIGHT = new Ambient(1, 0, 0, 1);
    // What the server sends by: the quietest case.
    public static final Ambient QUIET_NIGHT = CLEAR_NIGHT;
    public static final Ambient RAIN = new Ambient(0, 1, 0, 1);
    public static final Ambient STORM = new Ambient(0, 1, 1, 1);

    public Ambient {
        night = clamp01(night);
        rain = clamp01(rain);
        thunder = clamp01(thunder);
        exposure = clamp01(exposure);
    }

    public Ambient(double night, double rain, double thunder) {
        this(night, rain, thunder, 1.0);
    }

    // How dark the sky is at a time of day in ticks, from the sun's angle as the game works it out, 0 by day and 1 at
    // night, held in 64 steps: the server and the client read the same clock, so both blend day and night alike.
    public static double nightAt(long dayTime) {
        double day = dayTime / 24000.0 - 0.25;
        day -= Math.floor(day);
        double angle = (day * 2.0 + (0.5 - Math.cos(day * Math.PI) / 2.0)) / 3.0;
        double sun = Math.cos(angle * 2.0 * Math.PI);
        double night = 1.0 - (0.5 + 2.0 * Math.max(-0.25, Math.min(0.25, sun)));
        return Math.round(clamp01(night) * NIGHT_STEPS) / NIGHT_STEPS;
    }

    // No weather, at a time of day: what the server sends by.
    public static Ambient quiet(double night) {
        return night == 1.0 ? QUIET_NIGHT : night == 0.0 ? CLEAR_DAY : new Ambient(night, 0.0, 0.0, 1.0);
    }

    private static double clamp01(double v) {
        return Double.isNaN(v) || v <= 0.0 ? 0.0 : Math.min(1.0, v);
    }
}
