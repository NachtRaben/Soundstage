package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.BandEq.Target;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Chain;
import com.nachtraben.soundstage.core.acoustics.model.Part;
import com.nachtraben.soundstage.core.acoustics.model.Regions;

import java.util.Arrays;

// What the planner may ask of a stream's band shape: targets between floorDb and ceilingDb, a move once a region is
// stepDb off, clamped shelves; a region's level is the shape's power averaged under the voice's chain.
public final class EqShape {
    private static final int FIT_PASSES = 8;
    private static final double FIT_DB = 0.02;
    private static final int POINTS = Bands.COUNT * Regions.GRID;
    // The fit's unknowns: the gain, then the shelf at each region corner.
    private static final int UNKNOWNS = BandEq.SECTIONS + 1;
    private final double stepDb;
    private final double floorDb;
    private final double ceilingDb;
    private final double lowShelfMinDb;
    private final double lowShelfMaxDb;
    private final double highShelfMinDb;
    private final double highShelfMaxDb;
    private final double[] cornerHz = new double[BandEq.SECTIONS];
    // Per grid point: cos w and cos 2w, then sin w and sin 2w.
    private final double[] trig = new double[4 * POINTS];
    // Each shelf's response at each grid point per dB of its gain, which steers the fit's steps.
    private final double[] unitDb = new double[BandEq.SECTIONS * POINTS];
    private final Target silent;

    public EqShape(double stepDb, double floorDb, double ceilingDb, double lowShelfMinDb, double lowShelfMaxDb,
                   double highShelfMinDb, double highShelfMaxDb, Regions regions) {
        this.stepDb = stepDb;
        this.floorDb = floorDb;
        this.ceilingDb = ceilingDb;
        this.lowShelfMinDb = lowShelfMinDb;
        this.lowShelfMaxDb = lowShelfMaxDb;
        this.highShelfMinDb = highShelfMinDb;
        this.highShelfMaxDb = highShelfMaxDb;
        for (int k = 0; k < BandEq.SECTIONS; k++) cornerHz[k] = regions.cornerHz(k);
        double[] unit = new double[BandEq.COEFFS];
        double[] terms = new double[BandEq.POWER_TERMS];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < Regions.GRID; i++) {
                int at = b * Regions.GRID + i;
                double w = 2.0 * Math.PI * regions.gridHz(b, i) / BandEq.RATE;
                trig[2 * at] = Math.cos(w);
                trig[2 * at + 1] = Math.cos(2.0 * w);
                trig[2 * POINTS + 2 * at] = Math.sin(w);
                trig[2 * POINTS + 2 * at + 1] = Math.sin(2.0 * w);
                for (int k = 0; k < BandEq.SECTIONS; k++) {
                    BandEq.shelf(BandEq.HIGH_SHELF[k], cornerHz[k], 1.0, unit, 0);
                    BandEq.powerTerms(unit, 0, terms, 0);
                    unitDb[k * POINTS + at] = 10.0 * Math.log10(BandEq.sectionPower(terms, 0, trig[2 * at],
                            trig[2 * at + 1]));
                }
            }
        }
        double[] floor = new double[Bands.COUNT];
        Arrays.fill(floor, floorDb);
        double[] none = new double[Bands.COUNT];
        Arrays.fill(none, Double.NEGATIVE_INFINITY);
        this.silent = new Target(floor, BandEq.identity(), 0.0, false, 2, BandEq.ALL_SHELVES, none,
                new double[UNKNOWNS], null, null);
    }

    public double floorDb() {
        return floorDb;
    }

    public double ceilingDb() {
        return ceilingDb;
    }

    public double lowShelfMinDb() {
        return lowShelfMinDb;
    }

    public double lowShelfMaxDb() {
        return lowShelfMaxDb;
    }

    public double highShelfMinDb() {
        return highShelfMinDb;
    }

    public double highShelfMaxDb() {
        return highShelfMaxDb;
    }

    public Target silent() {
        return silent;
    }

    // The held target while every region is within stepDb of it; heard holds each region's audibility fade, 0 to 1,
    // or is null where all are heard alike.
    public Target toward(Target held, double[] wantDb, boolean silence, Part part, Chain chain, double[] heard) {
        return toward(held, wantDb, silence, part, chain, heard, null);
    }

    // The same, each region landed as the engine renders it straight ahead (engine: its power at each grid point, or
    // null for a flat pan): an HRTF that takes more at one end of a region weighs that end less.
    public Target toward(Target held, double[] wantDb, boolean silence, Part part, Chain chain, double[] heard,
                         double[] engine) {
        if (silence) return silent;
        int anchor = part.kind().refBand();
        int shelves = shelves(part);
        boolean same = held != null && !held.silent() && held.anchor == anchor && held.shelves == shelves;
        if (same && near(held.wantDb, wantDb)) return held;
        double[] want = new double[Bands.COUNT];
        for (int b = 0; b < Bands.COUNT; b++) want[b] = clamp(wantDb[b], floorDb, ceilingDb);
        if (anchor == Target.FLAT.anchor && shelves == Target.FLAT.shelves && near(Target.FLAT.wantDb, want)) {
            return Target.FLAT;
        }
        int played = 0;
        for (int b = 0; b < Bands.COUNT; b++) if (part.kind().plays(b)) played |= 1 << b;
        int pivot = anchor == 0 && (shelves & 1) == 0 ? 1 : anchor;
        double[] shares = chain.shares();
        return build(want, anchor, pivot, shelves, played, engine == null ? shares : heardShares(shares, engine),
                shares, heard, same ? held : null);
    }

    // The chain's shares weighed by the engine's power, each region's summing to one again.
    private static double[] heardShares(double[] shares, double[] engine) {
        double[] out = new double[POINTS];
        for (int b = 0; b < Bands.COUNT; b++) {
            double sum = 0.0;
            for (int i = 0; i < Regions.GRID; i++) sum += shares[b * Regions.GRID + i] * engine[b * Regions.GRID + i];
            for (int i = 0; i < Regions.GRID; i++) {
                int at = b * Regions.GRID + i;
                out[at] = sum > 0.0 ? shares[at] * engine[at] / sum : shares[at];
            }
        }
        return out;
    }

    // A crossover's passband takes no shelf: a subwoofer has only the one at its top region's edge, and a high-passed
    // speaker no bass shelf.
    static int shelves(Part part) {
        if (part.kind().refBand() == 0) return 1;
        return part.cross() == Part.CrossoverType.HIGH_PASS ? BandEq.ALL_SHELVES & ~1 : BandEq.ALL_SHELVES;
    }

    private boolean near(double[] held, double[] want) {
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!(Math.abs(clamp(want[b], floorDb, ceilingDb) - held[b]) < stepDb)) return false;
        }
        return true;
    }

    // Newton's steps under fitShares: each shelf lands its region, the gain the pivot, and a clamped shelf's region
    // gives way, sharing the gain by how much more it is heard; chainShares stay with the target for the engine's sum.
    Target build(double[] want, int anchor, int pivot, int shelves, int played, double[] fitShares,
                 double[] chainShares, double[] heard, Target from) {
        double[] shares = fitShares;
        double[] slope = slopes(shares);
        double[] x = new double[UNKNOWNS];
        if (from != null) {
            System.arraycopy(from.settingsDb, 0, x, 0, UNKNOWNS);
        } else {
            x[1] = want[0] - want[1];
            x[2] = want[1] - want[2];
            x[3] = want[3] - want[2];
        }
        int free = 1 | (shelves << 1);
        free &= clampShelves(x, shelves);
        if (from == null) {
            x[0] = want[pivot];
            for (int k = 0; k < BandEq.SECTIONS; k++) x[0] -= slope[pivot * BandEq.SECTIONS + k] * x[k + 1];
        }
        int[] landed = new int[UNKNOWNS];
        for (int u = 0; u < UNKNOWNS; u++) {
            landed[u] = u == 0 ? pivot : landedRegion(u - 1, pivot);
            if ((played & (1 << landed[u])) == 0) free &= ~(1 << u);
        }
        double[] c = BandEq.identity();
        double[] level = new double[Bands.COUNT];
        double[] share = new double[Bands.COUNT];
        double[] scratch = new double[UNKNOWNS * (UNKNOWNS + 2)];
        double[] terms = new double[BandEq.SECTIONS * BandEq.POWER_TERMS];
        for (int pass = 0; ; pass++) {
            coefficients(x, c);
            levels(c, x, played, shares, terms, level);
            gainShares(pivot, landed, free, shelves, played, heard, share);
            if (pass == FIT_PASSES || worstMiss(want, level, landed, free, share) < FIT_DB) break;
            step(want, level, landed, free, slope, x, scratch, share);
            free &= clampShelves(x, shelves);
        }
        boolean flat = x[1] == 0.0 && x[2] == 0.0 && x[3] == 0.0;
        return new Target(want, c, Math.pow(10.0, x[0] / 20.0), flat, anchor, shelves, level, x, this, chainShares);
    }

    // Each played region's response at its level, fitted as a + b u where the voice's power lies (its chain's shares
    // and the shape's own power), then scaled so the region's power is its level's exactly; level elsewhere.
    double[] terms(Target t, double[] shares) {
        double[] terms = BandEq.level();
        double[] c = t.coefficients;
        double[] x = t.settingsDb;
        double[] g = new double[2 * Regions.GRID];
        double[] h = new double[2];
        for (int b = 0; b < Bands.COUNT; b++) {
            if (Double.isNaN(t.levelDb[b])) continue;
            double power = 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                int at = b * Regions.GRID + i;
                h[0] = 1.0;
                h[1] = 0.0;
                for (int k = 0; k < BandEq.SECTIONS; k++) {
                    if (x[k + 1] == 0.0) continue;
                    BandEq.sectionTimes(c, k * BandEq.COEFFS, trig[2 * at], trig[2 * POINTS + 2 * at], trig[2 * at + 1],
                            trig[2 * POINTS + 2 * at + 1], h);
                }
                g[2 * i] = h[0];
                g[2 * i + 1] = h[1];
                power += shares[at] * (h[0] * h[0] + h[1] * h[1]);
            }
            fit(g, power, shares, b, terms);
        }
        return terms;
    }

    // Weighted least squares of a + b u to the region's response g, per unit of its power.
    private static void fit(double[] g, double power, double[] shares, int b, double[] terms) {
        int o = b * BandEq.TERMS;
        if (!(power > 0.0)) return;
        double s0 = 0.0;
        double s1 = 0.0;
        double s2 = 0.0;
        double[] rhs = new double[BandEq.TERMS];
        for (int i = 0; i < Regions.GRID; i++) {
            double u = Regions.place(i);
            double gr = g[2 * i];
            double gi = g[2 * i + 1];
            double w = shares[b * Regions.GRID + i] * (gr * gr + gi * gi);
            s0 += w;
            s1 += w * u;
            s2 += w * u * u;
            rhs[0] += w * gr;
            rhs[1] += w * gi;
            rhs[2] += w * u * gr;
            rhs[3] += w * u * gi;
        }
        double det = s0 * s2 - s1 * s1;
        for (int part = 0; part < 2; part++) {
            terms[o + part] = (s2 * rhs[part] - s1 * rhs[2 + part]) / det;
            terms[o + 2 + part] = (s0 * rhs[2 + part] - s1 * rhs[part]) / det;
        }
        double fitted = 0.0;
        for (int i = 0; i < Regions.GRID; i++) {
            double u = Regions.place(i);
            double re = terms[o] + u * terms[o + 2];
            double im = terms[o + 1] + u * terms[o + 3];
            fitted += shares[b * Regions.GRID + i] * (re * re + im * im);
        }
        double scale = 1.0 / Math.sqrt(fitted);
        for (int k = 0; k < BandEq.TERMS; k++) terms[o + k] *= scale;
    }

    // The region a shelf at a corner lands: the one across the corner from the gain's.
    private static int landedRegion(int corner, int pivot) {
        return pivot <= corner ? corner + 1 : corner;
    }

    // Each shelf held within its range; the free bits of the unknowns that still move.
    private int clampShelves(double[] x, int shelves) {
        int free = 1;
        for (int k = 0; k < BandEq.SECTIONS; k++) {
            if ((shelves & (1 << k)) == 0) {
                x[k + 1] = 0.0;
                continue;
            }
            boolean high = BandEq.HIGH_SHELF[k];
            double lo = high ? highShelfMinDb : lowShelfMinDb;
            double hi = high ? highShelfMaxDb : lowShelfMaxDb;
            double held = clamp(x[k + 1], lo, hi);
            if (held == x[k + 1]) free |= 1 << (k + 1);
            x[k + 1] = held;
        }
        return free;
    }

    private void coefficients(double[] x, double[] c) {
        Arrays.fill(c, 0.0);
        for (int k = 0; k < BandEq.SECTIONS; k++) {
            if (x[k + 1] != 0.0) {
                BandEq.shelf(BandEq.HIGH_SHELF[k], cornerHz[k], x[k + 1], c, k * BandEq.COEFFS);
            } else {
                c[k * BandEq.COEFFS] = 1.0;
            }
        }
    }

    // Each played region's level in dB: the gain and the shelves' power averaged under the chain's shares.
    private void levels(double[] c, double[] x, int played, double[] shares, double[] terms, double[] out) {
        int active = 0;
        for (int k = 0; k < BandEq.SECTIONS; k++) {
            if (x[k + 1] == 0.0) continue;
            BandEq.powerTerms(c, k * BandEq.COEFFS, terms, active * BandEq.POWER_TERMS);
            active++;
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            if ((played & (1 << b)) == 0) {
                out[b] = Double.NaN;
                continue;
            }
            double sum = 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                int at = b * Regions.GRID + i;
                double p = 1.0;
                for (int k = 0; k < active; k++) {
                    p *= BandEq.sectionPower(terms, k * BandEq.POWER_TERMS, trig[2 * at], trig[2 * at + 1]);
                }
                sum += shares[at] * p;
            }
            out[b] = x[0] + 10.0 * Math.log10(sum);
        }
    }

    // How far each region moves per dB of each shelf under the chain's shares, a region's row at a time.
    private double[] slopes(double[] shares) {
        double[] slope = new double[Bands.COUNT * BandEq.SECTIONS];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int k = 0; k < BandEq.SECTIONS; k++) {
                double sum = 0.0;
                for (int i = 0; i < Regions.GRID; i++) {
                    int at = b * Regions.GRID + i;
                    sum += shares[at] * unitDb[k * POINTS + at];
                }
                slope[b * BandEq.SECTIONS + k] = sum;
            }
        }
        return slope;
    }

    // The gain's share of each region: the pivot's fade, and for each played region an available shelf at its clamp
    // leaves to give way, how much more it is heard than the pivot; all the pivot's where all are heard alike.
    private static void gainShares(int pivot, int[] landed, int free, int shelves, int played, double[] heard,
                                   double[] share) {
        Arrays.fill(share, 0.0);
        double base = heard == null ? 1.0 : heard[pivot];
        double sum = base;
        share[pivot] = base;
        for (int u = 1; heard != null && u < UNKNOWNS; u++) {
            int region = landed[u];
            if ((free & (1 << u)) != 0 || (shelves & (1 << (u - 1))) == 0 || (played & (1 << region)) == 0) continue;
            double more = Math.max(0.0, heard[region] - base);
            share[region] += more;
            sum += more;
        }
        if (!(sum > 0.0)) {
            share[pivot] = 1.0;
            return;
        }
        for (int b = 0; b < Bands.COUNT; b++) share[b] /= sum;
    }

    // A region's miss, or for the gain its shares' misses together.
    private static double miss(double[] want, double[] level, int[] landed, int u, double[] share) {
        if (u > 0) return want[landed[u]] - level[landed[u]];
        double sum = 0.0;
        for (int b = 0; b < Bands.COUNT; b++) if (share[b] > 0.0) sum += share[b] * (want[b] - level[b]);
        return sum;
    }

    private static double worstMiss(double[] want, double[] level, int[] landed, int free, double[] share) {
        double worst = 0.0;
        for (int u = 0; u < UNKNOWNS; u++) {
            if ((free & (1 << u)) != 0) worst = Math.max(worst, Math.abs(miss(want, level, landed, u, share)));
        }
        return worst;
    }

    // One Newton step over the unknowns still free, each against its region's miss, the gain against its shares'.
    private static void step(double[] want, double[] level, int[] landed, int free, double[] slope, double[] x,
                             double[] m, double[] share) {
        int n = Integer.bitCount(free);
        int r = 0;
        for (int row = 0; row < UNKNOWNS; row++) {
            if ((free & (1 << row)) == 0) continue;
            int col = 0;
            for (int u = 0; u < UNKNOWNS; u++) {
                if ((free & (1 << u)) == 0) continue;
                m[r * (n + 1) + col++] = row == 0 ? sharedSlope(slope, share, u)
                        : u == 0 ? 1.0 : slope[landed[row] * BandEq.SECTIONS + u - 1];
            }
            m[r * (n + 1) + n] = miss(want, level, landed, row, share);
            r++;
        }
        if (!solve(m, n)) return;
        r = 0;
        for (int u = 0; u < UNKNOWNS; u++) {
            if ((free & (1 << u)) != 0) x[u] += m[r++ * (n + 1) + n];
        }
    }

    // How far the gain's shares move per dB of an unknown.
    private static double sharedSlope(double[] slope, double[] share, int u) {
        if (u == 0) return 1.0;
        double sum = 0.0;
        for (int b = 0; b < Bands.COUNT; b++) if (share[b] > 0.0) sum += share[b] * slope[b * BandEq.SECTIONS + u - 1];
        return sum;
    }

    // Gaussian elimination with partial pivoting on an n by n + 1 matrix; the answer replaces the last column.
    private static boolean solve(double[] m, int n) {
        int w = n + 1;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int r = col + 1; r < n; r++) if (Math.abs(m[r * w + col]) > Math.abs(m[pivot * w + col])) pivot = r;
            if (Math.abs(m[pivot * w + col]) < 1.0e-9) return false;
            for (int k = 0; k < w; k++) {
                double t = m[col * w + k];
                m[col * w + k] = m[pivot * w + k];
                m[pivot * w + k] = t;
            }
            for (int r = 0; r < n; r++) {
                if (r == col) continue;
                double f = m[r * w + col] / m[col * w + col];
                for (int k = col; k < w; k++) m[r * w + k] -= f * m[col * w + k];
            }
        }
        for (int r = 0; r < n; r++) m[r * w + n] /= m[r * w + r];
        return true;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
