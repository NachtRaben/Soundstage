package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.acoustics.AirAbsorption;

// The air's loss over each region: ISO 9613-1 at every grid frequency, power-averaged over a spectrum, tabled once over
// the metres of air (0, then 1 m to MAX_M evenly in log), and read on the tick in a straight line between two points.
public final class AirLoss {
    public static final int POINTS = 128;
    // Past the air filter's longest fit, so every path the model takes lies inside the table.
    private static final double MAX_M = 8192.0;
    private static final double STEP = Math.log(MAX_M) / (POINTS - 2);

    private AirLoss() {
    }

    // Each region's loss in dB at each point, for a spectrum given as a power at each region grid point.
    public static double[] table(double[] gridPower, Regions regions, AirAbsorption air) {
        double[] out = new double[Bands.COUNT * POINTS];
        double[] alpha = new double[Regions.GRID];
        for (int b = 0; b < Bands.COUNT; b++) {
            double total = 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                alpha[i] = air.lossDb(regions.gridHz(b, i), 1.0);
                total += gridPower[b * Regions.GRID + i];
            }
            for (int k = 1; k < POINTS; k++) {
                double m = metres(k);
                double heard = 0.0;
                for (int i = 0; i < Regions.GRID; i++) {
                    heard += gridPower[b * Regions.GRID + i] * Math.pow(10.0, -alpha[i] * m / 10.0);
                }
                out[b * POINTS + k] = total > 0.0 ? -10.0 * Math.log10(heard / total) : 0.0;
            }
        }
        return out;
    }

    // The metres of air at a point.
    public static double metres(int k) {
        return k == 0 ? 0.0 : Math.exp((k - 1) * STEP);
    }

    // Where a path's metres of air fall in a table, worked out once for every region and table read at them.
    public static double position(double metres) {
        if (!(metres > 0.0)) return 0.0;
        if (metres < 1.0) return metres;
        double u = 1.0 + Math.log(metres) / STEP;
        return u >= POINTS - 1 ? POINTS - 1 : u;
    }

    public static double db(double[] table, int band, double position) {
        int k = (int) position;
        int at = band * POINTS + k;
        if (k >= POINTS - 1) return table[at];
        return table[at] + (position - k) * (table[at + 1] - table[at]);
    }
}
