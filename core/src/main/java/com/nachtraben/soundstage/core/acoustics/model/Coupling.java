package com.nachtraben.soundstage.core.acoustics.model;

// Which members add in step in a region: boxes of one hang (at most hangBlocks tall), or members nearer than a share of
// the region's centre wavelength, both playing to the audience; any other pair adds by power there.
public final class Coupling {
    private final double[] halfWaveSq = new double[Bands.COUNT];
    private final double widestSq;
    private final double hangBlocks;

    public Coupling(Regions regions, double soundSpeed, double hangBlocks, double inStepWavelengths) {
        for (int b = 0; b < Bands.COUNT; b++) {
            double half = soundSpeed / regions.centreHz(b) * inStepWavelengths;
            halfWaveSq[b] = half * half;
        }
        double widest = 0.0;
        for (double sq : halfWaveSq) widest = Math.max(widest, sq);
        this.widestSq = widest;
        this.hangBlocks = hangBlocks;
    }

    // oneHang: whether two boxes in a column may be of one hang; a
    // caller that can't tell passes true, the most it adds.
    public boolean inStep(int band, KindSpec a, double ax, double ay, double az, KindSpec b, double bx, double by,
                          double bz, boolean oneHang) {
        return inStep(halfWaveSq[band], a, ax, ay, az, b, bx, by, bz, oneHang);
    }

    // Whether the pair adds in step in any region: the longest half wavelength's, so a pair it refuses adds by power
    // everywhere.
    public boolean inStepAnywhere(KindSpec a, double ax, double ay, double az, KindSpec b, double bx, double by,
                                  double bz, boolean oneHang) {
        return inStep(widestSq, a, ax, ay, az, b, bx, by, bz, oneHang);
    }

    // The farthest apart along any one axis two members can stand and add in step.
    public double reachBlocks() {
        return Math.max(Math.sqrt(widestSq), 0.5);
    }

    private boolean inStep(double halfSq, KindSpec a, double ax, double ay, double az, KindSpec b, double bx,
                           double by, double bz, boolean oneHang) {
        if (!a.audience || !b.audience) return false;
        double dx = ax - bx;
        double dy = ay - by;
        double dz = az - bz;
        if (oneHang && a.elementM > 0.0 && b.elementM > 0.0 && Math.abs(dx) < 0.5 && Math.abs(dz) < 0.5
                && Math.abs(dy) < hangBlocks) {
            return true;
        }
        return dx * dx + dy * dy + dz * dz < halfSq;
    }
}
