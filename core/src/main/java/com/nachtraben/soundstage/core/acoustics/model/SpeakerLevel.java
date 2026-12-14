package com.nachtraben.soundstage.core.acoustics.model;

// A speaker's on-axis level at 1 m per region in dB SPL for a 0 dBFS recording: its kind's rating, its chain and the
// receiver's crossover averaged over the region, its placement, and its drive, never past its capability.
public final class SpeakerLevel {
    private final Regions regions;
    private final Programme programme;
    private final PlacementLevels placement;
    // How far a recording can be driven before its peaks reach full scale: minus its true peak.
    private final double headroomDb;

    public SpeakerLevel(Programme programme, PlacementLevels placement, double truePeakDbfs) {
        this.regions = programme.regions();
        this.programme = programme;
        this.placement = placement;
        this.headroomDb = -truePeakDbfs;
    }

    // NaN where its kind plays nothing in the band.
    public double programmeDb(Part p, int band, double masterDb) {
        return programmeDb(p, band, masterDb, 0.0, 0.0);
    }

    // The stream's master as played, then the speaker's trim and extra gain drive it, held at its capability: the
    // kind's rating with the recording's peaks at full scale, and in each region what its cones can move.
    public double programmeDb(Part p, int band, double masterDb, double trimDb, double extraDb) {
        if (!p.kind().plays(band)) return Double.NaN;
        if (masterDb == Double.NEGATIVE_INFINITY || trimDb == Double.NEGATIVE_INFINITY) {
            return Double.NEGATIVE_INFINITY;
        }
        double drive = driveDb(masterDb, trimDb, extraDb);
        return levelDb(p, band, drive, drive);
    }

    // The level at a drive, its cones held as at holdDriveDb (the planner's 100% transfer, held as the real drive holds
    // it); a subwoofer's shelf carries only its upper region's loss, so each region takes its own region's place.
    public double levelDb(Part p, int band, double driveDb, double holdDriveDb) {
        KindSpec k = p.kind();
        if (!k.plays(band)) return Double.NaN;
        if (driveDb == Double.NEGATIVE_INFINITY) return Double.NEGATIVE_INFINITY;
        int placed = k.refBand() == 0 ? 0 : band;
        return k.a1mDb[band] + regionDb(p, band, holdDriveDb) + driveDb + placeDb(p, placed);
    }

    // How far the cones hold a region under what a drive asks of it: 0 until a frequency in it reaches their travel.
    public double holdDb(Part p, int band, double driveDb) {
        if (!p.kind().plays(band)) return 0.0;
        return regionDb(p, band) - regionDb(p, band, driveDb);
    }

    // The stream (its master as played, Volume.playedDb) with a voice's trim and extra gain, peaks never past full
    // scale: above 100% the limiter holds the peaks and lifts what lies between, so a voice plays that lift, no more.
    public double driveDb(double masterDb, double trimDb, double extraDb) {
        return Math.min(masterDb + trimDb + extraDb, Math.max(masterDb, headroomDb));
    }

    public double headroomDb() {
        return headroomDb;
    }

    // What the part's place does against its rating: planes, a muffling front block and a choked port.
    public double placeDb(Part p, int band) {
        KindSpec k = p.kind();
        double l = placement.placeDb(band, p.floorLike(), p.walls(), p.floorM(), k)
                + placement.portDb(band, k.ports, p.portBlocked());
        return p.frontWeight() > 0.0 ? l + placement.frontDbWeighted(band, p.frontWeight()) : l;
    }

    public void programmeDb(Part p, double masterDb, double[] out) {
        for (int b = 0; b < Bands.COUNT; b++) out[b] = programmeDb(p, b, masterDb);
    }

    // The part's chain and the receiver's crossover on it, power-averaged over the region under the programme.
    public double regionDb(Part p, int band) {
        return regionDb(p, band, Double.NEGATIVE_INFINITY);
    }

    // The same at a drive, each frequency held where the cones reach their linear travel (ConeTravel): a driver
    // stops there, and an active speaker's limiter holds it there, so the region gives way from its lowest notes up.
    public double regionDb(Part p, int band, double driveDb) {
        KindSpec k = p.kind();
        boolean naturalHighPass = !k.skipsNaturalHighPass(p.cross(), p.crossHz());
        double[] power = k.chainPower(naturalHighPass, p.characterPeaks());
        double[] travel = k.travelPower(naturalHighPass);
        double drive = Math.pow(10.0, driveDb / 10.0);
        int o = band * Regions.GRID;
        double sum = 0.0;
        for (int i = 0; i < Regions.GRID; i++) {
            double played = power[o + i] * crossoverPower(p, regions.gridHz(band, i));
            sum += programme.weight(band, i) * Math.min(played, 1.0 / (travel[o + i] * drive));
        }
        return sum > 0.0 ? 10.0 * Math.log10(sum / programme.weightSum(band)) : Double.NEGATIVE_INFINITY;
    }

    // The receiver's fourth-order Linkwitz-Riley crossover; a subwoofer with none low-passes at its own maximum.
    static double crossoverPower(Part p, double hz) {
        switch (p.cross()) {
            case LOW_PASS: {
                double h = lowPass(hz / p.crossHz());
                return h * h;
            }
            case HIGH_PASS: {
                double h = 1.0 - lowPass(hz / p.crossHz());
                return h * h;
            }
            default: {
                if (p.kind().crossoverMaxHz <= 0.0) return 1.0;
                double h = lowPass(hz / p.kind().crossoverMaxHz);
                return h * h;
            }
        }
    }

    // A Linkwitz-Riley low-pass's magnitude at hz / fc; its high-pass is one less.
    private static double lowPass(double x) {
        double x2 = x * x;
        return 1.0 / (1.0 + x2 * x2);
    }
}
