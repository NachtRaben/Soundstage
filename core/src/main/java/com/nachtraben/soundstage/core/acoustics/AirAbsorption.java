package com.nachtraben.soundstage.core.acoustics;

// Treble lost to the air: ISO 9613-1 over the listener's own distance, never reach, trim or volume, so a listener
// standing still hears no change in tone when a volume changes.
public record AirAbsorption(double temperatureK, double humidityPct, double stepMetres, double holdSteps) {
    // No step held yet.
    public static final int NO_STEP = -1;

    // Steps of stepMetres, held until the air is holdSteps from the held one: a walking listener doesn't move the
    // filter each tick, nor one at a boundary flip it.
    public int stepAt(int held, double metres) {
        if (!(metres > 0.0)) return 0;
        double steps = metres / stepMetres;
        if (held != NO_STEP && Math.abs(steps - held) < holdSteps) return held;
        return (int) Math.min(Math.round(steps), Integer.MAX_VALUE);
    }

    public float metresOfStep(int step) {
        return step <= 0 ? 0.0f : (float) (step * stepMetres);
    }

    // ISO 9613-1's attenuation through this many metres of air at this frequency, in dB.
    public double lossDb(double frequency, double metres) {
        double t = temperatureK / 293.15;
        double saturation = Math.pow(10.0, -6.8346 * Math.pow(273.16 / temperatureK, 1.261) + 4.6151);
        double h = humidityPct * saturation;
        double oxygen = 24.0 + 4.04e4 * h * (0.02 + h) / (0.391 + h);
        double nitrogen = Math.pow(t, -0.5) * (9.0 + 280.0 * h * Math.exp(-4.170 * (Math.pow(t, -1.0 / 3.0) - 1.0)));
        double f2 = frequency * frequency;
        double alpha = 8.686 * f2 * (1.84e-11 * Math.sqrt(t) + Math.pow(t, -2.5)
                * (0.01275 * Math.exp(-2239.1 / temperatureK) / (oxygen + f2 / oxygen)
                + 0.1068 * Math.exp(-3352.0 / temperatureK) / (nitrogen + f2 / nitrogen)));
        return alpha * metres;
    }
}
