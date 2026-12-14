package com.nachtraben.soundstage.core.acoustics.model;

// ISO 9613-2's ground term against free field, each region's octave rows power-averaged by the share of its power each
// carries.
public final class Ground {
    // FIXED: reach and the delivery bound put every source at reachSourceHeight. MEMBERS: at the members' own heights.
    public enum ReachHeight { FIXED, MEMBERS }

    // The octave rows of ISO 9613-2 Table 3, in Hz.
    private static final double[] ROW_HZ = {63, 125, 250, 500, 1000, 2000, 4000, 8000};
    public static final int ROWS = ROW_HZ.length;

    private final double factor;
    private final double metresPerBlock;
    private final double earHeight;
    private final double reachSourceHeight;
    private final ReachHeight reachHeight;
    private final int[] firstRow = new int[Bands.COUNT];
    private final int[] rowCount = new int[Bands.COUNT];
    private final double[] earTerms = new double[4];
    private final double[] pinkShare = new double[Bands.COUNT * ROWS];

    public Ground(double factor, double earHeight, double reachSourceHeight, Programme programme) {
        this(factor, earHeight, reachSourceHeight, programme, 1.0, ReachHeight.FIXED);
    }

    // Distances over the ground come in blocks, each metresPerBlock metres; heights stay at a metre a block.
    public Ground(double factor, double earHeight, double reachSourceHeight, Programme programme, double metresPerBlock,
                  ReachHeight reachHeight) {
        Regions regions = programme.regions();
        this.reachHeight = reachHeight;
        this.factor = factor;
        this.metresPerBlock = metresPerBlock;
        this.earHeight = earHeight;
        this.reachSourceHeight = reachSourceHeight;
        heightTerms(earHeight, earTerms);
        for (int b = 0; b < Bands.COUNT; b++) {
            firstRow[b] = -1;
            for (int row = 0; row < ROW_HZ.length; row++) {
                if (ROW_HZ[row] < regions.lowEdgeHz(b) || ROW_HZ[row] >= regions.highEdgeHz(b)) continue;
                if (firstRow[b] < 0) firstRow[b] = row;
                rowCount[b]++;
            }
            if (rowCount[b] == 0) throw new IllegalArgumentException("no ISO 9613-2 octave lies in region " + b);
            for (int i = 0; i < Regions.GRID; i++) {
                pinkShare[b * ROWS + rowOf(b, regions.gridHz(b, i))] += programme.weight(b, i) / programme.weightSum(b);
            }
        }
    }

    // The region's own octave row nearest hz: each frequency takes its octave's ground, within the region's rows.
    public int rowOf(int band, double hz) {
        int best = firstRow[band];
        for (int row = firstRow[band] + 1; row < firstRow[band] + rowCount[band]; row++) {
            if (Math.abs(Math.log(hz / ROW_HZ[row])) < Math.abs(Math.log(hz / ROW_HZ[best]))) best = row;
        }
        return best;
    }

    // Each region's rows' shares under the programme alone: a member with a flat chain, as reach takes it.
    public double[] pinkShares() {
        return pinkShare;
    }

    public double metresPerBlock() {
        return metresPerBlock;
    }

    public double earHeight() {
        return earHeight;
    }

    // Where reach and the delivery bound, which know no heights, put the source's acoustic centre over the ground.
    public double reachSourceHeight() {
        return reachSourceHeight;
    }

    // A member's height for reach and the bound: its own acoustic centre over its floor, or NaN for the fixed one.
    public double reachHeight(Part p) {
        return reachHeight == ReachHeight.MEMBERS ? p.floorM() : Double.NaN;
    }

    // The ground's loss in a region over dp blocks of ground with the source hs and the listener's ear hr above it,
    // against free field, its rows weighed by shares (pinkShares for a flat chain); negative where the ground adds.
    public double regionDb(int band, double dp, double hs, double[] shares) {
        double d = Math.max(0.0, dp * metresPerBlock);
        double far = 1.0 - Math.exp(-d / 50.0);
        double farSquared = 1.0 - Math.exp(-2.8e-6 * d * d);
        double s1 = Math.exp(-0.12 * (hs - 5.0) * (hs - 5.0));
        double s2 = Math.exp(-0.09 * hs * hs);
        double s3 = Math.exp(-0.46 * hs * hs);
        double s4 = Math.exp(-0.9 * hs * hs);
        double sum = 0.0;
        double q = middleQ(d, hs);
        for (int row = firstRow[band]; row < firstRow[band] + rowCount[band]; row++) {
            sum += shares[band * ROWS + row] * rowPower(row, far, farSquared, q, s1, s2, s3, s4);
        }
        return -10.0 * Math.log10(sum);
    }

    public double regionDb(int band, double dp, double hs) {
        return regionDb(band, dp, hs, pinkShare);
    }

    // Every row's ground term as a power ratio, worked out once for a path; regionsDb weighs them by a chain's shares.
    public void rowPowers(double dp, double hs, double[] out) {
        double d = Math.max(0.0, dp * metresPerBlock);
        double far = 1.0 - Math.exp(-d / 50.0);
        double farSquared = 1.0 - Math.exp(-2.8e-6 * d * d);
        double s1 = Math.exp(-0.12 * (hs - 5.0) * (hs - 5.0));
        double s2 = Math.exp(-0.09 * hs * hs);
        double s3 = Math.exp(-0.46 * hs * hs);
        double s4 = Math.exp(-0.9 * hs * hs);
        double q = middleQ(d, hs);
        for (int row = 0; row < ROWS; row++) out[row] = rowPower(row, far, farSquared, q, s1, s2, s3, s4);
    }

    // Every region's ground loss from a path's row powers, each region's rows weighed by shares.
    public void regionsDb(double[] rowPowers, double[] shares, double[] out) {
        for (int b = 0; b < Bands.COUNT; b++) {
            double sum = 0.0;
            for (int row = firstRow[b]; row < firstRow[b] + rowCount[b]; row++) {
                sum += shares[b * ROWS + row] * rowPowers[row];
            }
            out[b] = -10.0 * Math.log10(sum);
        }
    }

    private double middleQ(double d, double hs) {
        double sum = hs + earHeight;
        return d <= 30.0 * sum ? 0.0 : 1.0 - 30.0 * sum / d;
    }

    // One octave row's A_s + A_r + A_m as a power ratio.
    private double rowPower(int row, double far, double farSquared, double q, double s1, double s2, double s3,
                            double s4) {
        double a = side(row, far, farSquared, s1, s2, s3, s4)
                + side(row, far, farSquared, earTerms[0], earTerms[1], earTerms[2], earTerms[3]) + middle(row, q);
        return Math.pow(10.0, -a / 10.0);
    }

    // A_s or A_r of one octave row, from the terms e^(-0.12 (h - 5)^2), e^(-0.09 h^2), e^(-0.46 h^2), e^(-0.9 h^2).
    private double side(int row, double far, double farSquared, double e1, double e2, double e3, double e4) {
        switch (row) {
            case 0:
                return -1.5;
            case 1:
                return -1.5 + factor * (1.5 + 3.0 * e1 * far + 5.7 * e2 * farSquared);
            case 2:
                return -1.5 + factor * (1.5 + 8.6 * e2 * far);
            case 3:
                return -1.5 + factor * (1.5 + 14.0 * e3 * far);
            case 4:
                return -1.5 + factor * (1.5 + 5.0 * e4 * far);
            default:
                return -1.5 * (1.0 - factor);
        }
    }

    private double middle(int row, double q) {
        return row == 0 ? -3.0 * q : -3.0 * q * (1.0 - factor);
    }

    private static void heightTerms(double h, double[] out) {
        out[0] = Math.exp(-0.12 * (h - 5.0) * (h - 5.0));
        out[1] = Math.exp(-0.09 * h * h);
        out[2] = Math.exp(-0.46 * h * h);
        out[3] = Math.exp(-0.9 * h * h);
    }
}
