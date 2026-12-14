package com.nachtraben.soundstage.core.acoustics.model;

// fullAtDb: a band plays fully at this margin over its hearing floor and fades to silence at 0. voiceHoldDb: a voiced
// speaker keeps its voice until a margin falls this far under 0.
public record Fades(double fullAtDb, double voiceHoldDb) {

    // A band's fade: smoothstep over fullAtDb above its hearing floor; silent at 0.
    public double bandFade(double marginDb) {
        return Smooth.step(marginDb / fullAtDb);
    }

    // The receiver's natural fade.
    public double natural(double marginDb) {
        return bandFade(marginDb);
    }

    // A speaker's own gate: the system's bound at its distance less the taper, over the same width as the band fades.
    public double gate(double systemMarginDb, double taperDb) {
        return bandFade(systemMarginDb - taperDb);
    }

    // The natural and limit fades combine by the stronger attenuation, never multiplied.
    public static double combined(double natural, double gate) {
        return Math.min(natural, gate);
    }

    public static boolean candidate(double natural, double gate) {
        return Math.min(natural, gate) > 0.0;
    }

    // A voiced speaker stays voiced while both margins are above -voiceHoldDb, so an edge doesn't churn.
    public boolean keepsVoice(double marginDb, double gateMarginDb) {
        return marginDb > -voiceHoldDb && gateMarginDb > -voiceHoldDb;
    }
}
