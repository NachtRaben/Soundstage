package com.nachtraben.soundstage.core.acoustics.model;

// What placement does to a cabinet's level per region: the radiated power each rigid plane it touches adds, by the
// image method, the muffling of a block on its firing face, and the cost of a choked port.
public final class PlacementLevels {
    // The plane term is tabled once over the acoustic centre's distance from the plane, every 5 cm to 32 m.
    private static final double STEP_M = 0.05;
    private static final int POINTS = 641;

    private final double[] planeDb = new double[Bands.COUNT * POINTS];
    private final double hardGroundDb;
    private final double wallM;
    private final double[] inFrontDb;
    private final double[] portBlockedDb;
    // Clearance halves at this front gap, in blocks.
    private final double gapHalfBlocks;

    public PlacementLevels(Programme programme, double soundSpeed, double hardGroundDb, double wallM,
                           double[] inFrontDb, double[] portBlockedDb, double gapHalfBlocks) {
        this.hardGroundDb = hardGroundDb;
        this.wallM = wallM;
        this.inFrontDb = inFrontDb.clone();
        this.portBlockedDb = portBlockedDb.clone();
        this.gapHalfBlocks = gapHalfBlocks;
        Regions regions = programme.regions();
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int n = 0; n < POINTS; n++) {
                double d = n * STEP_M;
                double sum = 0.0;
                for (int i = 0; i < Regions.GRID; i++) {
                    double x = 4.0 * Math.PI * regions.gridHz(b, i) * d / soundSpeed;
                    sum += programme.weight(b, i) * (1.0 + (x == 0.0 ? 1.0 : Math.sin(x) / x));
                }
                planeDb[b * POINTS + n] = 10.0 * Math.log10(sum / programme.weightSum(b));
            }
        }
    }

    // One rigid plane d metres from the acoustic centre: 10 log10 of the programme's mean of 1 + sin(2kd) / (2kd).
    public double planeDb(int band, double d) {
        double u = Math.max(0.0, d) / STEP_M;
        int n = (int) u;
        if (n >= POINTS - 1) return planeDb[band * POINTS + POINTS - 1];
        double f = u - n;
        int at = band * POINTS + n;
        return planeDb[at] + f * (planeDb[at + 1] - planeDb[at]);
    }

    // Floor or ceiling planes at floorM, walls half a block behind; each plane's own term, corners their sum.
    public double gainDb(int band, int floorLike, int walls, double floorM) {
        return floorLike * planeDb(band, floorM) + walls * planeDb(band, wallM);
    }

    // What a half-space rating carries of its plane, as this model rebuilds a hard floor under the kind's centre: the
    // plane term, coherent in the deep bass, and the hard ground's own term, about 6 dB in the deep bass and 3 above.
    public double halfSpaceDb(int band, double centreM) {
        return hardGroundDb + planeDb(band, centreM);
    }

    // Against the rating: a half-space rating has its plane taken out, so the floor counts once, here and in the ground
    // term along the path.
    public double placeDb(int band, int floorLike, int walls, double floorM, KindSpec kind) {
        double rated = kind.ratedInHalfSpace ? halfSpaceDb(band, kind.centreM) : 0.0;
        return gainDb(band, floorLike, walls, floorM) - rated;
    }

    // Smooth clearance decay 1 / (1 + (g / gapHalfBlocks)^2) in [0, 1].
    public double clearanceWeight(double gapBlocks) {
        if (Double.isNaN(gapBlocks) || gapBlocks <= 0.0) return 1.0;
        double g = gapBlocks / gapHalfBlocks;
        return 1.0 / (1.0 + g * g);
    }

    // A block on the firing face: the full preset times coverage (0..1) and a clearance that fades with the gap.
    public double frontDb(int band, double coverage, double gapBlocks) {
        return inFrontDb[band] * coverage * clearanceWeight(gapBlocks);
    }

    public double frontDbWeighted(int band, double weight) {
        return inFrontDb[band] * Placement.clamp01(weight);
    }

    public double frontDbWeighted(int band, double coverage, double clearance) {
        return frontDbWeighted(band, Placement.frontWeight(coverage, clearance));
    }

    public double frontDb(int band, int packed) {
        return frontDbWeighted(band, Placement.frontWeight(packed));
    }

    // The most a solid block against a ported kind's outlets costs; 0 for a kind without them.
    public double portDb(int band, boolean ports, boolean blocked) {
        return ports && blocked ? portBlockedDb[band] : 0.0;
    }

    public double portDb(int band, KindSpec kind, int packed) {
        return Placement.measured(packed) ? portDb(band, kind.ports, Placement.portBlocked(packed)) : 0.0;
    }
}
