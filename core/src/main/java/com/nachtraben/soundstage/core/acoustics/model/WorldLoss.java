package com.nachtraben.soundstage.core.acoustics.model;

// What the world takes from a path beyond spreading, air and the ground, per region, as no world is read: AVERAGE, the
// shares of foliage, hills and buildings; LAW, a loss per doubling past each region's knee, never under AVERAGE's.
public final class WorldLoss {
    public enum Model { AVERAGE, LAW }

    private static final double LN2 = Math.log(2.0);

    private final double[] foliageDbPerM;
    private final double foliageShare;
    private final double foliageMaxM;
    private final double[] hillDbPerM = new double[Bands.COUNT];
    private final double hillMaxDb;
    private final double[] builtDbPerM = new double[Bands.COUNT];
    private final double builtMaxDb;
    private final double[] shadowDb;
    private final double shadowSpreadM;
    private final Model model;
    private final double[] lawDbPerDoubling;
    private final double[] lawKneeM;

    public WorldLoss(double[] foliageDbPerM, double foliageShare, double foliageMaxM, double[] hillDb,
                     double hillSpacingM, double hillMaxDb, double[] housingDbPerM, double builtShare,
                     double housingMaxDb, double[] shadowDayDb, double shadowSpreadM) {
        this(foliageDbPerM, foliageShare, foliageMaxM, hillDb, hillSpacingM, hillMaxDb, housingDbPerM, builtShare,
                housingMaxDb, shadowDayDb, shadowSpreadM, Model.AVERAGE, new double[Bands.COUNT],
                new double[] {1.0, 1.0, 1.0, 1.0});
    }

    public WorldLoss(double[] foliageDbPerM, double foliageShare, double foliageMaxM, double[] hillDb,
                     double hillSpacingM, double hillMaxDb, double[] housingDbPerM, double builtShare,
                     double housingMaxDb, double[] shadowDayDb, double shadowSpreadM, Model model,
                     double[] lawDbPerDoubling, double[] lawKneeM) {
        this.model = model;
        this.lawDbPerDoubling = lawDbPerDoubling.clone();
        this.lawKneeM = lawKneeM.clone();
        this.foliageDbPerM = foliageDbPerM.clone();
        this.foliageShare = foliageShare;
        this.foliageMaxM = foliageMaxM;
        for (int b = 0; b < Bands.COUNT; b++) hillDbPerM[b] = hillDb[b] / hillSpacingM;
        this.hillMaxDb = hillMaxDb;
        for (int b = 0; b < Bands.COUNT; b++) builtDbPerM[b] = housingDbPerM[b] * builtShare;
        this.builtMaxDb = housingMaxDb;
        this.shadowDb = shadowDayDb.clone();
        this.shadowSpreadM = shadowSpreadM;
    }

    // Over a path of r metres from the rating's metre on, night 0 by day and 1 at night.
    public double db(int band, double r, double night) {
        if (!(r > 1.0)) return 0.0;
        double m = r - 1.0;
        double shadow = (1.0 - night) * shadowDb[band] * Math.min(m / shadowSpreadM, 1.0);
        double terrain = foliageDbPerM[band] * Math.min(foliageShare * m, foliageMaxM)
                + Math.min(hillDbPerM[band] * m, hillMaxDb)
                + Math.min(builtDbPerM[band] * m, builtMaxDb);
        if (model == Model.LAW && r > lawKneeM[band]) {
            // Near the speakers the averaged terrain still holds, so nothing short carries farther than under it.
            terrain = Math.max(terrain, lawDbPerDoubling[band] * Math.log(r / lawKneeM[band]) / LN2);
        }
        return terrain + shadow;
    }
}
