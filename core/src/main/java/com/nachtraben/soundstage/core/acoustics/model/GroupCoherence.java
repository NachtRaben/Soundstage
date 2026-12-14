package com.nachtraben.soundstage.core.acoustics.model;

// How two members sharing a signal add: per region, the mean of Re(H_i H_j* e^(-jk dr)) over their whole chains, the
// region power of their sum exactly, tabled per pair from each grid bin's tabled means of cos(k dr) and sin(k dr).
public final class GroupCoherence {
    private static final double MIN_M = 1.0e-4;
    private static final double MAX_M = 2048.0;
    private static final int POINTS = 600;
    // A pair's table per region: its value in step, then the cosine and sine parts at each point.
    private static final int REGION = 2 * POINTS + 2;
    private static final double EULER_GAMMA = 0.5772156649015329;
    // Per region in moments(): three complex means.
    public static final int MOMENTS = 6;

    private final double logMin = Math.log(MIN_M);
    private final double step = (Math.log(MAX_M) - Math.log(MIN_M)) / (POINTS - 1);
    private final float[] cosBin = new float[Bands.COUNT * Regions.GRID * POINTS];
    private final float[] sinBin = new float[Bands.COUNT * Regions.GRID * POINTS];
    private final Programme programme;
    private final double maxLiftDb;

    // maxLiftDb: the most the members are lifted where the engine's sum falls under the real one.
    public GroupCoherence(Programme programme, double soundSpeed, double maxLiftDb) {
        this.programme = programme;
        this.maxLiftDb = maxLiftDb;
        Regions regions = programme.regions();
        double[] ciEdge = new double[Regions.GRID + 1];
        double[] siEdge = new double[Regions.GRID + 1];
        for (int b = 0; b < Bands.COUNT; b++) {
            double lo = Math.log(regions.lowEdgeHz(b));
            double width = (Math.log(regions.highEdgeHz(b)) - lo) / Regions.GRID;
            for (int n = 0; n < POINTS; n++) {
                double x = Math.exp(logMin + n * step);
                for (int e = 0; e <= Regions.GRID; e++) {
                    double z = 2.0 * Math.PI * Math.exp(lo + e * width) * x / soundSpeed;
                    ciEdge[e] = ci(z);
                    siEdge[e] = si(z);
                }
                for (int i = 0; i < Regions.GRID; i++) {
                    int at = (b * Regions.GRID + i) * POINTS + n;
                    cosBin[at] = (float) ((ciEdge[i + 1] - ciEdge[i]) / width);
                    sinBin[at] = (float) ((siEdge[i + 1] - siEdge[i]) / width);
                }
            }
        }
    }

    public double maxLiftDb() {
        return maxLiftDb;
    }

    // Each region's mean of Re(H_a H_b* e^(-jk dr)) over |dr|, dr being a's arrival less b's in metres; a pair's
    // table, built once when a receiver's chains change.
    public double[] table(Chain a, Chain b) {
        double[] out = new double[Bands.COUNT * REGION];
        for (int band = 0; band < Bands.COUNT; band++) {
            int o = band * REGION;
            double weights = programme.weightSum(band);
            for (int i = 0; i < Regions.GRID; i++) {
                double w = programme.weight(band, i) / weights;
                double re = w * (a.re(band, i) * b.re(band, i) + a.im(band, i) * b.im(band, i));
                double im = w * (a.im(band, i) * b.re(band, i) - a.re(band, i) * b.im(band, i));
                out[o] += re;
                int bin = (band * Regions.GRID + i) * POINTS;
                for (int n = 0; n < POINTS; n++) {
                    out[o + 2 + 2 * n] += re * cosBin[bin + n];
                    out[o + 3 + 2 * n] += im * sinBin[bin + n];
                }
            }
        }
        return out;
    }

    // Per region, the mean of H_a H_b* u^n e^(-jk dr) for n 0 to 2 (u: Regions.place), complex at out[6 band + 2n]:
    // two voices whose band shapes are a + b u there add by these as the engine sums them, delay and all.
    public void moments(Chain a, Chain b, double dr, double[] out) {
        double position = position(dr);
        double sign = dr < 0.0 ? -1.0 : 1.0;
        int n = position < 0.0 ? 0 : Math.min((int) position, POINTS - 2);
        double f = position < 0.0 ? 0.0 : Math.min(1.0, position - n);
        for (int band = 0; band < Bands.COUNT; band++) {
            double weights = programme.weightSum(band);
            int o = band * MOMENTS;
            for (int k = 0; k < MOMENTS; k++) out[o + k] = 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                double w = programme.weight(band, i) / weights;
                double xr = w * (a.re(band, i) * b.re(band, i) + a.im(band, i) * b.im(band, i));
                double xi = w * (a.im(band, i) * b.re(band, i) - a.re(band, i) * b.im(band, i));
                double cos = 1.0;
                double sin = 0.0;
                if (position >= 0.0) {
                    int at = (band * Regions.GRID + i) * POINTS + n;
                    cos = cosBin[at] + f * (cosBin[at + 1] - cosBin[at]);
                    sin = sign * (sinBin[at] + f * (sinBin[at + 1] - sinBin[at]));
                }
                double yr = xr * cos + xi * sin;
                double yi = xi * cos - xr * sin;
                double u = Regions.place(i);
                out[o] += yr;
                out[o + 1] += yi;
                out[o + 2] += u * yr;
                out[o + 3] += u * yi;
                out[o + 4] += u * u * yr;
                out[o + 5] += u * u * yi;
            }
        }
    }

    // Where |dr| falls in a table, worked out once for all four regions; -1 for members in step.
    public double position(double dr) {
        double d = Math.abs(dr);
        if (d <= MIN_M) return -1.0;
        double u = (Math.log(d) - logMin) / step;
        return u >= POINTS - 1 ? POINTS - 1 : u;
    }

    // A pair's mean cross-spectrum at a position: sign is that of the arrival difference, negated for a table built
    // the other way round. 1 for a chain with itself in step.
    public static double at(double[] table, int band, double position, double sign) {
        int o = band * REGION;
        if (position < 0.0) return table[o];
        int n = (int) position;
        int at = o + 2 + 2 * n;
        if (n >= POINTS - 1) return table[at] + sign * table[at + 1];
        double f = position - n;
        double cos = table[at] + f * (table[at + 2] - table[at]);
        double sin = table[at + 1] + f * (table[at + 3] - table[at + 1]);
        return cos + sign * sin;
    }

    public Programme programme() {
        return programme;
    }

    // The cosine integral: its power series up to 16, the asymptotic series past it.
    static double ci(double z) {
        if (z <= 16.0) {
            double z2 = z * z;
            double term = 1.0;
            double sum = 0.0;
            for (int n = 1; n < 80; n++) {
                term *= -z2 / ((2.0 * n - 1.0) * (2.0 * n));
                double add = term / (2.0 * n);
                sum += add;
                if (Math.abs(add) < 1.0e-17 * Math.max(1.0, Math.abs(sum))) break;
            }
            return EULER_GAMMA + Math.log(z) + sum;
        }
        return auxF(z) * Math.sin(z) - auxG(z) * Math.cos(z);
    }

    // The sine integral, by the same two series.
    static double si(double z) {
        if (z <= 16.0) {
            double z2 = z * z;
            double term = z;
            double sum = z;
            for (int n = 1; n < 80; n++) {
                term *= -z2 / ((2.0 * n) * (2.0 * n + 1.0));
                double add = term / (2.0 * n + 1.0);
                sum += add;
                if (Math.abs(add) < 1.0e-17 * Math.max(1.0, Math.abs(sum))) break;
            }
            return sum;
        }
        return Math.PI / 2.0 - auxF(z) * Math.cos(z) - auxG(z) * Math.sin(z);
    }

    private static double auxF(double z) {
        double r = 1.0 / (z * z);
        return (1.0 - r * (2.0 - r * (24.0 - r * (720.0 - r * 40320.0)))) / z;
    }

    private static double auxG(double z) {
        double r = 1.0 / (z * z);
        return (1.0 - r * (6.0 - r * (120.0 - r * (5040.0 - r * 362880.0)))) * r;
    }
}
