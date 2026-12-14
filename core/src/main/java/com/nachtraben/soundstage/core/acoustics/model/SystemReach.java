package com.nachtraben.soundstage.core.acoustics.model;

// How far a system is heard: each region's level over distance against its hearing level, and the bend to the cap.
public final class SystemReach {
    private static final double NO_CAP_BLOCKS = 1.0e6;
    private static final int BISECTIONS = 80;

    private final Propagation propagation;
    private final Hearing hearing;
    private final ReachRules rules;

    public SystemReach(Propagation propagation, Hearing hearing, ReachRules rules) {
        this.propagation = propagation;
        this.hearing = hearing;
        this.rules = rules;
    }

    public ReachRules rules() {
        return rules;
    }

    // A region's margin over hearing at r blocks, no taper, each partition losing by its members' chains there as
    // reach puts it: a source of no size at the reach height over flat ground.
    public double marginDb(SystemBound bound, int band, Ambient a, double r) {
        double night = a.night();
        double full = propagation.lossDb(band, r, night, bound.shares(false), bound.airDb(false),
                bound.sourceHeight(false, band));
        double sub = propagation.lossDb(band, r, night, bound.shares(true), bound.airDb(true),
                bound.sourceHeight(true, band));
        return bound.levelDb(band, full, sub) - hearing.levelDb(band, a);
    }

    // The loudest margin over hearing any region would have at r blocks, no taper; -infinity if every one is silent.
    public double bestMarginDb(SystemBound bound, Ambient a, double r) {
        double best = Double.NEGATIVE_INFINITY;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (bound.plays(b)) best = Math.max(best, marginDb(bound, b, a, r));
        }
        return best;
    }

    // The bend a system gets under a cap, the server's and the client's alike; none with no cap (limit 0) or where the
    // system's own reach ends inside it.
    public ReachTaper taper(SystemBound bound, Ambient a, double limit) {
        if (!(limit > 0.0)) return ReachTaper.NONE;
        double m = bestMarginDb(bound, a, limit);
        if (m <= 0.0) return ReachTaper.NONE;
        return new ReachTaper(m, limit, rules.bendStart(limit, m));
    }

    // One region's margin over its hearing level at r blocks, less the taper.
    public double marginDb(SystemBound bound, int band, Ambient a, ReachTaper taper, double r) {
        return marginDb(bound, band, a, r) - taper.cutDb(r);
    }

    // The farthest distance, in blocks, where one region's margin is still at least thresholdDb: 0 when it is not even
    // at one block, the cap (or a million blocks) when it never falls under.
    public double distanceWhere(SystemBound bound, int band, Ambient a, ReachTaper taper, double thresholdDb,
                                double limit) {
        double rmax = limit > 0.0 ? limit : NO_CAP_BLOCKS;
        if (marginDb(bound, band, a, taper, 1.0) < thresholdDb) return 0.0;
        if (marginDb(bound, band, a, taper, rmax) >= thresholdDb) return rmax;
        double lo = 1.0;
        double hi = rmax;
        for (int i = 0; i < BISECTIONS; i++) {
            double m = Math.sqrt(lo * hi);
            if (marginDb(bound, band, a, taper, m) >= thresholdDb) lo = m;
            else hi = m;
        }
        return lo;
    }

    // The range that goes farthest at that threshold; limit 0 means no cap.
    public double reachBlocks(SystemBound bound, Ambient a, double limit, double thresholdDb) {
        ReachTaper taper = taper(bound, a, limit);
        double best = 0.0;
        for (int b = 0; b < Bands.COUNT; b++) {
            if (bound.plays(b)) best = Math.max(best, distanceWhere(bound, b, a, taper, thresholdDb, limit));
        }
        return best;
    }

    public double noticedBlocks(SystemBound bound, Ambient a, double limit) {
        return reachBlocks(bound, a, limit, rules.noticeDb());
    }

    public double faintBlocks(SystemBound bound, Ambient a, double limit) {
        return reachBlocks(bound, a, limit, rules.faintDb());
    }
}
