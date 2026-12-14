package com.nachtraben.soundstage.core;

import java.util.Arrays;

// A peak mark per region: it jumps up with the level, holds for two seconds, then falls 20 dB a second to the level.
public final class PeakHold {
    public static final double HOLD_SECONDS = 2.0;
    public static final double FALL_DB_PER_SECOND = 20.0;

    private final double[] peak;
    private final double[] hold;

    public PeakHold(int regions) {
        peak = new double[regions];
        hold = new double[regions];
        Arrays.fill(peak, Double.NEGATIVE_INFINITY);
    }

    // One step of `seconds` with each region's present level in dB.
    public void update(double[] levelDb, double seconds) {
        for (int b = 0; b < peak.length; b++) {
            double level = levelDb[b];
            if (level >= peak[b] || Double.isNaN(peak[b])) {
                peak[b] = level;
                hold[b] = HOLD_SECONDS;
            } else if (hold[b] > 0.0) {
                hold[b] -= seconds;
            } else {
                peak[b] = Math.max(level, peak[b] - FALL_DB_PER_SECOND * seconds);
            }
        }
    }

    // The marks; the array is the hold's own.
    public double[] peakDb() {
        return peak;
    }

    public void reset() {
        Arrays.fill(peak, Double.NEGATIVE_INFINITY);
        Arrays.fill(hold, 0.0);
    }
}
