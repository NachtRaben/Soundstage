package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Receiver;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Speaker;
import com.nachtraben.soundstage.core.acoustics.Setups.Member;
import com.nachtraben.soundstage.core.acoustics.Setups.Setup;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.core.link.DeliveryBound;

import java.util.Arrays;
import java.util.function.BooleanSupplier;

// A listener walking straight out in front of a standard setup: where each region falls silent, by the same planner the
// game plans with, and the reach and sending distance by the server's own bound.
public final class SetupWalk {
    public static final double MAX_BLOCKS = 4000.0;
    // A sending distance past this cap is a server's own choice; the table shows the default cap's.
    public static final int CAP = 1000;
    private static final double GROWTH = 1.05;
    private static final double MIN_STEP = 0.5;
    private static final int BISECTIONS = 10;
    private static final double SETTLED = 40.0;
    static final double MIN_EXTENT = 80.0;
    static final double MAX_EXTENT = 1000.0;

    // silentAt per region: blocks where it falls silent, 0 never heard, infinity still heard at MAX_BLOCKS.
    public record Walk(String setup, int volume, double[] silentAt, double reach, double sent) {
    }

    private final AcousticsData data;
    private final Setup setup;
    private final int volume;
    private final Ambient ambient;
    private final AcousticsPlanner planner;
    private final Speaker[] speakers;
    private final Receiver[] receivers;
    private final double[] margin = new double[Bands.COUNT];
    private final double[] level = new double[Bands.COUNT];

    private SetupWalk(AcousticsData data, Setup setup, int volume, Ambient ambient) {
        this.data = data;
        this.setup = setup;
        this.volume = volume;
        this.ambient = ambient;
        this.planner = new AcousticsPlanner(data);
        this.speakers = Setups.speakers(setup);
        this.receivers = new Receiver[] {Setups.receiver(data, setup, volume)};
        receivers[0].limit = CAP;
    }

    // Null when cancelled before it finished.
    public static Walk walk(AcousticsData data, Setup setup, int volume, Ambient ambient, BooleanSupplier cancelled) {
        return new SetupWalk(data, setup, volume, ambient).run(cancelled);
    }

    public static SetupWalk of(AcousticsData data, Setup setup, int volume, Ambient ambient) {
        return new SetupWalk(data, setup, volume, ambient);
    }

    // Each region's level at the listener's ears in dB SPL, at count even steps of distance from one block to `to`
    // blocks out in front, and each region's hearing floor.
    public record Series(double to, double[][] levelDb, double[] floorDb) {
        public int count() {
            return levelDb[0].length;
        }

        // Each region's margin over its floor at one of the series' points.
        public double[] marginsDb(int point) {
            double[] margins = new double[floorDb.length];
            for (int b = 0; b < margins.length; b++) margins[b] = levelDb[b][point] - floorDb[b];
            return margins;
        }
    }

    // How far a setup's curves are drawn: past the farthest region that falls silent, and never under the vanilla
    // distances' reach.
    public static double extent(double[] silentAt) {
        double far = 0.0;
        for (double s : silentAt) {
            if (!Double.isInfinite(s)) far = Math.max(far, s);
        }
        return Math.max(MIN_EXTENT, Math.min(MAX_EXTENT, Math.ceil(far * 1.15 / 10.0) * 10.0));
    }

    public Series series(double to, int count) {
        double[][] levels = new double[Bands.COUNT][count];
        for (int i = 0; i < count; i++) {
            plan(1.0 + (to - 1.0) * i / (count - 1));
            for (int b = 0; b < Bands.COUNT; b++) levels[b][i] = level[b];
        }
        double[] floors = new double[Bands.COUNT];
        for (int b = 0; b < Bands.COUNT; b++) floors[b] = planner.floorDb(b);
        return new Series(to, levels, floors);
    }

    private Walk run(BooleanSupplier cancelled) {
        double[] silentAt = new double[Bands.COUNT];
        Arrays.fill(silentAt, Double.NaN);
        boolean[] heard = new boolean[Bands.COUNT];
        double[] prevMargin = new double[Bands.COUNT];
        double prev = 0.0;
        for (double n = 1.0; n <= MAX_BLOCKS; n = Math.max(n * GROWTH, n + MIN_STEP)) {
            if (cancelled.getAsBoolean()) return null;
            plan(n);
            double[] m = margin.clone();
            boolean open = false;
            for (int b = 0; b < Bands.COUNT; b++) {
                if (!Double.isNaN(silentAt[b])) continue;
                if (heard[b] && prevMargin[b] > 0.0 && m[b] <= 0.0) {
                    silentAt[b] = crossing(b, prev, n);
                    continue;
                }
                if (m[b] > 0.0) heard[b] = true;
                if (heard[b] || n <= SETTLED) open = true;
            }
            System.arraycopy(m, 0, prevMargin, 0, Bands.COUNT);
            prev = n;
            if (!open) break;
        }
        for (int b = 0; b < Bands.COUNT; b++) {
            if (!heard[b]) silentAt[b] = 0.0;
            else if (Double.isNaN(silentAt[b])) silentAt[b] = Double.POSITIVE_INFINITY;
        }
        DeliveryBound bound = new DeliveryBound(data);
        bound.crossover(setup.crossoverHz());
        for (Member m : setup.members()) {
            bound.add(m.kind(), m.trim(), m.channel(), 0, Placement.pack(m.planes(), 0.0, 0.0, false), m.x() + 0.5,
                    m.y() + 0.5, m.z() + 0.5);
        }
        double lift = volume > 100 ? Volume.WHOLE_DRIVE : 0.0;
        double reach = bound.blocks(volume, lift, 0, ambient.night());
        double sent = bound.blocks(volume, lift, CAP, ambient.night()) + bound.marginBlocks();
        return new Walk(setup.name(), volume, silentAt, reach, sent);
    }

    // Where a region's margin falls to 0 between two steps, to a small share of the step.
    private double crossing(int band, double heardAt, double silentAt) {
        double lo = heardAt;
        double hi = silentAt;
        for (int i = 0; i < BISECTIONS; i++) {
            double mid = 0.5 * (lo + hi);
            plan(mid);
            if (margin[band] > 0.0) lo = mid;
            else hi = mid;
        }
        return 0.5 * (lo + hi);
    }

    // Planned twice: each speaker's levels take what the working before left (its band shape's miss), so the second
    // working, a hair away, is the one the game settles on standing there.
    private void plan(double n) {
        planner.planReach(ambient, 0.5, 0.0, -n + 0.5 - 1e-6, 0f, receivers, 1, speakers, speakers.length);
        planner.planReach(ambient, 0.5, 0.0, -n + 0.5, 0f, receivers, 1, speakers, speakers.length);
        for (int b = 0; b < Bands.COUNT; b++) {
            level[b] = receivers[0].bandDb(b);
            margin[b] = level[b] - planner.floorDb(b);
        }
    }
}
