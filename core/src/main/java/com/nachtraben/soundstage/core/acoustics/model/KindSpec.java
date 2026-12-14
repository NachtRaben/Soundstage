package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.dsp.FilterChain;

import java.util.List;

// One speaker kind as data: its rated maximum on axis at 1 m in dB SPL, size, beam angles, rear loss and voicing.
// beam is {whIn, whOut, wvIn, wvOut} in degrees; peaks are {Hz, Q, dB}; hpQ 0 means fourth order.
public final class KindSpec {
    public final String id;
    public final String name;
    public final Placement.Usual usual;
    // Published maximum SPL at 1 m on axis, reached at full scale with a 0 dBFS recording.
    public final double ratingDb;
    // The rating was taken in half space, on a plane: the model takes that half space out once.
    public final boolean ratedInHalfSpace;
    // Half the radiating size in metres: spreading is taken over max(1, hypot(r, halfSize)).
    public final double halfSize;
    // The acoustic centre's height over the floor or ceiling the kind stands on in its usual place, in metres.
    public final double centreM;
    // For an array element, the height of the real element it stands for and its splay range in degrees; 0 otherwise.
    public final double elementM;
    public final double[] splayDeg;
    public final double[] beam;
    public final double[] rearDb;
    // On-axis level at 1 m in usual placement in dB SPL, flat across played bands, NaN where unplayed.
    public final double[] a1mDb;
    public final boolean[] played;
    public final double hpHz;
    public final double hpQ;
    public final double[][] peaks;
    // Top roll-off, 0 for none.
    public final double lpHz;
    // A subwoofer's maximum operating crossover, 0 for a full-range kind.
    public final double crossoverMaxHz;
    // Whether a kind linked with a subwoofer keeps its character peaks; mains and towers leave their bass to it.
    public final boolean peaksWhenLinked;
    // Plays to the audience; a stage monitor plays to the stage.
    public final boolean audience;
    // The real drivers its cones stand for: what they can move bounds what the kind plays in the bass.
    public final Driver driver;
    // The kind's own chain as power at each region grid point: with and without its natural high-pass, each with and
    // without its character peaks.
    private final double[][] chainPower = new double[4][];
    // The cones' travel squared per unit of the voiced samples' power at each region grid point, as a share of
    // Xmax at full scale: with the samples carrying the natural high-pass, and without.
    private final double[][] travelPower = new double[2][];
    public final ConeLaw cones;
    public final List<Outlet> outlets;
    // True when at least one outlet fails the port-breathing screen against a flush block.
    public final boolean ports;
    private final FilterChain response;

    public KindSpec(String id, String name, Placement.Usual usual, double ratingDb, boolean ratedInHalfSpace,
                    double halfSize, double centreM,
                    double elementM,
                    double[] splayDeg, double[] beam, double[] rearDb,
                    boolean[] played, double hpHz, double hpQ, double[][] peaks, double lpHz, double crossoverMaxHz,
                    boolean peaksWhenLinked, boolean audience, Driver driver, ConeLaw cones, List<Outlet> outlets,
                    Regions regions) {
        this.id = id;
        this.name = name;
        this.usual = usual;
        this.ratingDb = ratingDb;
        this.ratedInHalfSpace = ratedInHalfSpace;
        this.halfSize = halfSize;
        this.centreM = centreM;
        this.elementM = elementM;
        this.splayDeg = splayDeg;
        this.beam = beam;
        this.rearDb = rearDb;
        this.played = played;
        this.hpHz = hpHz;
        this.hpQ = hpQ;
        this.peaks = peaks;
        this.lpHz = lpHz;
        this.crossoverMaxHz = crossoverMaxHz;
        this.peaksWhenLinked = peaksWhenLinked;
        this.audience = audience;
        this.driver = driver;
        this.cones = cones;
        this.outlets = List.copyOf(outlets);
        this.ports = anyChokes(this.outlets);
        this.a1mDb = new double[Bands.COUNT];
        // Rated flat on axis: the voicing filters carry the tone; directivity only says how much less goes elsewhere.
        for (int b = 0; b < Bands.COUNT; b++) {
            this.a1mDb[b] = played[b] ? ratingDb : Double.NaN;
        }
        this.response = KindResponse.filters(this, KindResponse.SAMPLE_RATE, true, true);
        for (int v = 0; v < chainPower.length; v++) {
            chainPower[v] = KindResponse.gridPower(this, regions, (v & 1) == 0, (v & 2) == 0);
        }
        for (int v = 0; v < travelPower.length; v++) {
            travelPower[v] = KindResponse.gridPower(ConeTravel.filter(this, driver, KindResponse.SAMPLE_RATE, v == 0),
                    regions);
        }
    }

    // Grid powers of the chain the audio plays: the natural high-pass unless a crossover above it replaces it.
    double[] chainPower(boolean naturalHighPass, boolean characterPeaks) {
        return chainPower[(naturalHighPass ? 0 : 1) | (characterPeaks ? 0 : 2)];
    }

    double[] travelPower(boolean naturalHighPass) {
        return travelPower[naturalHighPass ? 0 : 1];
    }

    // A receiver's high-pass at or above the kind's natural one takes its place: one rule for render and model.
    public boolean skipsNaturalHighPass(Part.CrossoverType side, double splitHz) {
        return crossoverMaxHz <= 0.0 && side == Part.CrossoverType.HIGH_PASS && splitHz >= hpHz;
    }

    public boolean characterPeaks(boolean subwooferLinked) {
        return !subwooferLinked || peaksWhenLinked;
    }

    double responseDb(double hz) {
        return response.response(KindResponse.SAMPLE_RATE, hz).decibels();
    }

    public boolean plays(int band) {
        return played[band];
    }

    // The region a kind's level is told in: the lowest for a subwoofer, voices for any other.
    public int refBand() {
        return refBand(crossoverMaxHz);
    }

    public static int refBand(double crossoverMaxHz) {
        return crossoverMaxHz > 0.0 ? 0 : 2;
    }

    public boolean omni() {
        return beam[0] >= 360.0 && beam[1] >= 360.0 && beam[2] >= 360.0 && beam[3] >= 360.0;
    }

    public double minPortScreen() {
        double min = 1.0;
        for (Outlet outlet : outlets) {
            min = Math.min(min, outlet.screen());
        }
        return min;
    }

    public boolean hasOutletOn(Outlet.Face face) {
        for (Outlet outlet : outlets) {
            if (outlet.face() == face) return true;
        }
        return false;
    }

    public boolean chokesOn(Outlet.Face face) {
        for (Outlet outlet : outlets) {
            if (outlet.face() == face && outlet.chokes()) return true;
        }
        return false;
    }

    public boolean chokesOn(Outlet.Face face, boolean mirrored) {
        return chokesOn(mirrored ? face.mirrored() : face);
    }

    private static boolean anyChokes(List<Outlet> outlets) {
        for (Outlet outlet : outlets) {
            if (outlet.chokes()) return true;
        }
        return false;
    }
}
