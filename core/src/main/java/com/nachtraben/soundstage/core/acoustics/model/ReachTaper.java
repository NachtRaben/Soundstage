package com.nachtraben.soundstage.core.acoustics.model;

// The bend added so a sound fades out by the reach cap: quadratic in log distance from where it starts, and worth
// `marginDb` (what the system would still have over its hearing level at the cap) at the cap, so it lands on the floor.
public record ReachTaper(double marginDb, double limit, double start) {
    public static final ReachTaper NONE = new ReachTaper(0.0, 0.0, 0.0);

    // The loss in dB the taper adds at r blocks.
    public double cutDb(double r) {
        if (marginDb == 0.0 || r <= start) return 0.0;
        double u = Math.log(r / start) / Math.log(limit / start);
        return marginDb * u * u;
    }
}
