package com.nachtraben.soundstage.core.acoustics.model;

// Films record their effects channel lfeRoutingDb down and play it back as far up; the window and band its share is
// measured over; and the most gain a voice takes above unity.
public record Playback(double lfeRoutingDb, double effectsShareSeconds, double effectsBandHz, double maxExcessGain) {

    // What the effects channel's share adds to a speaker on the LFE channel: the routing gain on that share alone.
    public double effectsDb(double share) {
        if (!(share > 0.0)) return 0.0;
        double s = Math.min(1.0, share);
        return 10.0 * Math.log10(1.0 + s * (Math.pow(10.0, lfeRoutingDb / 10.0) - 1.0));
    }
}
