package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;

// One speaker's reach alone, worked out again only when what it comes from changes: the search is too dear per tick.
public final class SpeakerReach {
    private final double[] l1Db = new double[Bands.COUNT];
    private final SystemBound bound = new SystemBound();
    private KindSpec spec;
    private Part part;
    private AcousticsData heldData;
    private Part heldPart;
    private double heldMasterDb = Double.NaN;
    private double heldTrimDb = Double.NaN;
    private Ambient heldAmbient;
    private double heldLimit = -1.0;
    private double heldThresholdDb = Double.NaN;
    private double blocks;

    // A kind in its usual place with no receiver crossover; masterDb is the master and trim in dB.
    public double blocks(AcousticsData data, KindSpec kind, double masterDb, Ambient a, double limit,
                         double thresholdDb) {
        return blocks(data, kind, masterDb, 0.0, a, limit, thresholdDb);
    }

    public double blocks(AcousticsData data, KindSpec kind, double masterDb, double trimDb, Ambient a, double limit,
                         double thresholdDb) {
        if (kind == null) return 0.0;
        if (kind != spec) {
            spec = kind;
            part = Part.alone(kind);
        }
        return blocks(data, part, data.chainAlone(kind), masterDb, trimDb, a, limit, thresholdDb);
    }

    // Blocks where the part alone, losing by its chain, still has thresholdDb over its hearing floors; limit 0 means
    // no cap.
    public double blocks(AcousticsData data, Part p, Chain chain, double masterDb, double trimDb, Ambient a,
                         double limit, double thresholdDb) {
        if (data == heldData && p == heldPart && masterDb == heldMasterDb && trimDb == heldTrimDb
                && a == heldAmbient && limit == heldLimit && thresholdDb == heldThresholdDb) {
            return blocks;
        }
        heldData = data;
        heldPart = p;
        heldMasterDb = masterDb;
        heldTrimDb = trimDb;
        heldAmbient = a;
        heldLimit = limit;
        heldThresholdDb = thresholdDb;
        if (masterDb == Double.NEGATIVE_INFINITY || trimDb == Double.NEGATIVE_INFINITY) {
            blocks = 0.0;
            return 0.0;
        }
        for (int b = 0; b < Bands.COUNT; b++) l1Db[b] = data.levels().programmeDb(p, b, masterDb, trimDb, 0.0);
        bound.single(l1Db, p.kind().refBand() == 0, chain);
        blocks = data.reach().reachBlocks(bound, a, limit, thresholdDb);
        return blocks;
    }
}
