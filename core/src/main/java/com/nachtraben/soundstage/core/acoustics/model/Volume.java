package com.nachtraben.soundstage.core.acoustics.model;

// LavaPlayer's own curve up to 100%; above 100%, linear up to maxPercent, the stream's limiter holding its peaks at
// limiterCeiling of full scale.
public record Volume(double curve, double maxPercent, double limiterCeiling) {
    // A receiver's master in dB: on the bundled curve 50% is -7.60 dB, 100% is 0.00 dB, 200% is +6.02 dB. The curve
    // passes unity just under 100%, where it is held, so the master never steps down at 100%.
    public double masterDb(double percent) {
        if (percent <= 0.0) return Double.NEGATIVE_INFINITY;
        if (percent < 100.0) return Math.min(0.0, 20.0 * Math.log10(Math.tan(percent * curve)));
        if (percent == 100.0) return 0.0;
        return 20.0 * Math.log10(Math.min(percent, maxPercent) / 100.0);
    }

    // Linear master gain: 0 at 0%, 1 at 100%, maxPercent / 100 at the top.
    public double masterGain(double percent) {
        if (percent <= 0.0) return 0.0;
        if (percent < 100.0) return Math.min(1.0, Math.tan(percent * curve));
        if (percent == 100.0) return 1.0;
        return Math.min(percent, maxPercent) / 100.0;
    }

    // A lift the limiter left whole: the stream plays the knob's full drive, as a track whose peaks stay under full
    // scale at that drive does.
    public static final double WHOLE_DRIVE = Double.POSITIVE_INFINITY;

    // The master as the stream plays it: the curve up to 100%; above it liftDb, what the stream's limiter leaves of the
    // drive between peaks (PlayedLevel), never under 100%'s nor over the knob's.
    public double playedDb(double percent, double liftDb) {
        double master = masterDb(percent);
        return master <= 0.0 ? master : Math.max(0.0, Math.min(master, liftDb));
    }

    public double playedGain(double percent, double liftDb) {
        if (percent <= 100.0) return masterGain(percent);
        return Math.pow(10.0, playedDb(percent, liftDb) / 20.0);
    }

    // The highest linear master a receiver plays at.
    public float maxMaster() {
        return (float) (maxPercent / 100.0);
    }

    // Whether a speaker makes any sound at all: neither its receiver's master nor its own trim at zero.
    public static boolean sounds(double master, double trim) {
        return master > 0.0 && trim > 0.0;
    }

    // A speaker's 0..1 trim in dB.
    public static double trimDb(double trim) {
        return trim <= 0.0 ? Double.NEGATIVE_INFINITY : 20.0 * Math.log10(Math.min(trim, 1.0));
    }
}
