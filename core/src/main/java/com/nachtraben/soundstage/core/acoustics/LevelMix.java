package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.model.Bands;

import java.util.Arrays;

// What a listener hears of several receivers at once: each region's levels added by power, and which receiver is the
// loudest. Reused tick after tick, so nothing is allocated per receiver.
public final class LevelMix {
    private final double[] power = new double[Bands.COUNT];
    private final double[] db = new double[Bands.COUNT];
    private int count;
    private int loudest = -1;
    private double loudestDb = Double.NEGATIVE_INFINITY;

    public void clear() {
        Arrays.fill(power, 0.0);
        count = 0;
        loudest = -1;
        loudestDb = Double.NEGATIVE_INFINITY;
    }

    // One receiver's level in each region, in dB SPL; a region
    // it does not reach (negative infinity or NaN) adds nothing.
    public void add(int id, double[] levelDb) {
        double peak = Double.NEGATIVE_INFINITY;
        for (int b = 0; b < Bands.COUNT; b++) {
            double v = levelDb[b];
            if (Double.isNaN(v) || v == Double.NEGATIVE_INFINITY) continue;
            power[b] += Math.pow(10.0, v / 10.0);
            peak = Math.max(peak, v);
        }
        count++;
        if (peak > loudestDb || loudest < 0) {
            loudestDb = peak;
            loudest = id;
        }
    }

    public int receivers() {
        return count;
    }

    // The id given with the receiver whose loudest region is loudest; -1 before any.
    public int loudest() {
        return loudest;
    }

    // Each region's summed level in dB SPL, negative infinity where nothing reaches it. The array is the mix's own.
    public double[] levelDb() {
        for (int b = 0; b < Bands.COUNT; b++) db[b] = toDb(power[b]);
        return db;
    }

    // All regions together.
    public double totalDb() {
        double sum = 0.0;
        for (double p : power) sum += p;
        return toDb(sum);
    }

    // A region's level from the music as the ring holds it (readDb, in dB against full scale): the ring already carries
    // the receiver's master, which bandDb counts as well, so the master comes off once.
    public static double liveDb(double bandDb, double masterDb, double readDb, double raiseDb) {
        if (readDb == Double.NEGATIVE_INFINITY) return Double.NEGATIVE_INFINITY;
        return liveDb(bandDb + readDb, masterDb, raiseDb);
    }

    // The same from a level already read with the music's own channel levels (Receiver.bandDb with them).
    public static double liveDb(double heardDb, double masterDb, double raiseDb) {
        if (heardDb == Double.NEGATIVE_INFINITY || masterDb == Double.NEGATIVE_INFINITY || Double.isNaN(heardDb)) {
            return Double.NEGATIVE_INFINITY;
        }
        return heardDb - masterDb + raiseDb;
    }

    // Two levels added by power.
    public static double sum(double aDb, double bDb) {
        return toDb(Math.pow(10.0, aDb / 10.0) + Math.pow(10.0, bDb / 10.0));
    }

    private static double toDb(double p) {
        return p > 0.0 ? 10.0 * Math.log10(p) : Double.NEGATIVE_INFINITY;
    }
}
