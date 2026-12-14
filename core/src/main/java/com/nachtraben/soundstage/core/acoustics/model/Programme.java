package com.nachtraben.soundstage.core.acoustics.model;

// The programme's spectrum relative to pink noise, as a weight at each region grid point: a region's level is the
// power average of a response under these weights, never its value at one frequency.
public final class Programme {
    private final Regions regions;
    private final double[] weight = new double[Bands.COUNT * Regions.GRID];
    private final double[] weightSum = new double[Bands.COUNT];

    // hz ascending with dB beside each, read in log frequency between points and held flat past the ends.
    public Programme(Regions regions, double[] hz, double[] db) {
        if (hz.length == 0 || hz.length != db.length) {
            throw new IllegalArgumentException("the programme's spectrum needs as many levels as frequencies");
        }
        this.regions = regions;
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < Regions.GRID; i++) {
                double w = Math.pow(10.0, levelDb(hz, db, regions.gridHz(b, i)) / 10.0);
                weight[b * Regions.GRID + i] = w;
                weightSum[b] += w;
            }
        }
    }

    public Regions regions() {
        return regions;
    }

    public double weight(int band, int i) {
        return weight[band * Regions.GRID + i];
    }

    public double weightSum(int band) {
        return weightSum[band];
    }

    private static double levelDb(double[] hz, double[] db, double f) {
        if (f <= hz[0]) return db[0];
        int last = hz.length - 1;
        if (f >= hz[last]) return db[last];
        int k = 1;
        while (hz[k] < f) k++;
        double u = Math.log(f / hz[k - 1]) / Math.log(hz[k] / hz[k - 1]);
        return db[k - 1] + u * (db[k] - db[k - 1]);
    }
}
