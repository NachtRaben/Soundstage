package com.nachtraben.soundstage.core.acoustics.model;

import java.util.Arrays;

// Every member as if at one distance, full-range members and subwoofers each losing by their own chains, power-weighed,
// for a stereo source of any correlation up to the programme's: a few products per ear there.
public final class SystemBound {
    static final int FULL_FULL = 0;
    static final int FULL_SUB = 1;
    static final int SUB_SUB = 2;
    private static final int PARTS = 3;
    private static final int STRIDE = 2 * PARTS;
    private static final double DB_TO_AMP = Math.log(10.0) / 20.0;

    // Per region and ear: alone, then together, each full-range with full-range, with subwoofers, subwoofers with
    // subwoofers.
    private final double[] parts = new double[Bands.COUNT * 2 * STRIDE];
    private final double[] correlation = new double[Bands.COUNT];
    // Per partition, full-range then subwoofers: each region's ground rows' shares and air over distance (AirLoss).
    private final double[][] shares = {new double[Bands.COUNT * Ground.ROWS], new double[Bands.COUNT * Ground.ROWS]};
    private final double[][] air = {new double[Bands.COUNT * AirLoss.POINTS], new double[Bands.COUNT * AirLoss.POINTS]};
    private final double[] weight = new double[2];
    // Per partition and region, the members' acoustic centres over their floors weighed by power; NaN when reach takes
    // the ground's fixed height instead (Ground.ReachHeight).
    private final double[][] height = {new double[Bands.COUNT], new double[Bands.COUNT]};
    private final double[] heightWeight = new double[2];

    // One member heard alone, both ears alike; NaN or -infinity marks a silent region.
    public static SystemBound of(double[] l1Db, boolean subwoofer, Chain chain) {
        SystemBound bound = new SystemBound();
        bound.single(l1Db, subwoofer, chain);
        return bound;
    }

    public void single(double[] l1Db, boolean subwoofer, Chain chain) {
        single(l1Db, subwoofer, chain.rowShares(), chain.airDb());
    }

    // One source heard alone that loses by the given ground rows' shares and air table: Ground.pinkShares and
    // Propagation.flatAirDb for a flat one, a rating with no chain of its own.
    public void single(double[] l1Db, boolean subwoofer, double[] rowShares, double[] airDb) {
        Arrays.fill(parts, 0.0);
        for (int sub = 0; sub < 2; sub++) {
            System.arraycopy(rowShares, 0, shares[sub], 0, shares[sub].length);
            System.arraycopy(airDb, 0, air[sub], 0, air[sub].length);
            Arrays.fill(height[sub], Double.NaN);
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            double l = l1Db[b];
            if (Double.isNaN(l) || l == Double.NEGATIVE_INFINITY) continue;
            double power = Math.exp(2.0 * DB_TO_AMP * l);
            for (int ear = 0; ear < 2; ear++) {
                set(b, ear, false, subwoofer ? 0.0 : power, 0.0, subwoofer ? power : 0.0);
            }
        }
    }

    // A region's losses are gathered from its members anew: startLosses, addLoss for each, then finishLosses.
    void startLosses(int band) {
        for (int sub = 0; sub < 2; sub++) {
            Arrays.fill(shares[sub], band * Ground.ROWS, (band + 1) * Ground.ROWS, 0.0);
            Arrays.fill(air[sub], band * AirLoss.POINTS, (band + 1) * AirLoss.POINTS, 0.0);
            weight[sub] = 0.0;
            height[sub][band] = 0.0;
            heightWeight[sub] = 0.0;
        }
    }

    // heightM NaN: this member takes the ground's fixed height for reach.
    void addLoss(int band, boolean subwoofer, Chain chain, double power, double heightM) {
        int sub = subwoofer ? 1 : 0;
        if (!Double.isNaN(heightM)) {
            height[sub][band] += power * heightM;
            heightWeight[sub] += power;
        }
        double[] own = chain.rowShares();
        for (int row = 0; row < Ground.ROWS; row++) {
            shares[sub][band * Ground.ROWS + row] += power * own[band * Ground.ROWS + row];
        }
        double[] arriving = chain.airPower();
        for (int k = band * AirLoss.POINTS; k < (band + 1) * AirLoss.POINTS; k++) air[sub][k] += power * arriving[k];
        weight[sub] += power;
    }

    // A partition with nothing in the region keeps a flat chain's shares, so its loss stays finite.
    void finishLosses(int band, Ground ground, double[] flatAir) {
        for (int sub = 0; sub < 2; sub++) {
            double w = weight[sub];
            for (int row = 0; row < Ground.ROWS; row++) {
                int at = band * Ground.ROWS + row;
                shares[sub][at] = w > 0.0 ? shares[sub][at] / w : ground.pinkShares()[at];
            }
            for (int k = band * AirLoss.POINTS; k < (band + 1) * AirLoss.POINTS; k++) {
                air[sub][k] = w > 0.0 ? -10.0 * Math.log10(air[sub][k] / w) : flatAir[k];
            }
            double hw = heightWeight[sub];
            height[sub][band] = hw > 0.0 ? height[sub][band] / hw : Double.NaN;
        }
    }

    // A partition's source height for reach in a region, or NaN for the ground's fixed one.
    public double sourceHeight(boolean subwoofers, int band) {
        return height[subwoofers ? 1 : 0][band];
    }

    // A partition's ground rows' shares, full-range or subwoofers.
    public double[] shares(boolean subwoofers) {
        return shares[subwoofers ? 1 : 0];
    }

    // A partition's air over distance, its members' arriving power averaged by their power.
    public double[] airDb(boolean subwoofers) {
        return air[subwoofers ? 1 : 0];
    }

    void correlation(int band, double rho) {
        correlation[band] = rho;
    }

    void set(int band, int ear, boolean together, double fullFull, double fullSub, double subSub) {
        int at = (band * 2 + ear) * STRIDE + (together ? PARTS : 0);
        parts[at + FULL_FULL] = fullFull;
        parts[at + FULL_SUB] = fullSub;
        parts[at + SUB_SUB] = subSub;
    }

    // Whether anything plays in the region.
    public boolean plays(int band) {
        int at = band * 2 * STRIDE;
        for (int i = 0; i < 2 * STRIDE; i++) {
            if (parts[at + i] != 0.0) return true;
        }
        return false;
    }

    // The louder ear's level in a region with full-range members losing fullLossDb and subwoofers subLossDb on the way,
    // or minus infinity where nothing plays.
    public double levelDb(int band, double fullLossDb, double subLossDb) {
        double power = power(band, Math.exp(-DB_TO_AMP * fullLossDb), Math.exp(-DB_TO_AMP * subLossDb));
        return power > 0.0 ? 10.0 * Math.log10(power) : Double.NEGATIVE_INFINITY;
    }

    // The best margin over the floors any region has, with each region's loss on the way for each partition and its
    // floor as a power in hearPower; -infinity when nothing plays.
    public double marginDb(double[] fullLossDb, double[] subLossDb, double[] hearPower) {
        double best = 0.0;
        for (int b = 0; b < Bands.COUNT; b++) {
            double p = power(b, Math.exp(-DB_TO_AMP * fullLossDb[b]), Math.exp(-DB_TO_AMP * subLossDb[b]));
            best = Math.max(best, p / hearPower[b]);
        }
        return best > 0.0 ? 10.0 * Math.log10(best) : Double.NEGATIVE_INFINITY;
    }

    private double power(int band, double full, double sub) {
        double best = 0.0;
        for (int ear = 0; ear < 2; ear++) {
            int at = (band * 2 + ear) * STRIDE;
            double alone = sum(at, full, sub);
            double together = sum(at + PARTS, full, sub);
            best = Math.max(best, alone + Math.max(0.0, correlation[band] * together));
        }
        return best;
    }

    private double sum(int at, double full, double sub) {
        return full * full * parts[at + FULL_FULL] + 2.0 * full * sub * parts[at + FULL_SUB]
                + sub * sub * parts[at + SUB_SUB];
    }
}
