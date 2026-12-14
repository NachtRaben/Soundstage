package com.nachtraben.soundstage.core.dsp;

import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.model.Part;
import com.nachtraben.soundstage.core.acoustics.model.Part.CrossoverType;

public final class SpeakerCrossovers {

    public static final int DEFAULT_HZ = 80;

    private static final int[] CHOICES = {60, 80, 100, 120, 150};

    private SpeakerCrossovers() {
    }

    public static int[] choices() {
        return CHOICES.clone();
    }

    public static boolean allowed(int hz) {
        for (int choice : CHOICES) {
            if (choice == hz) return true;
        }
        return false;
    }

    public static int orDefault(int hz) {
        return allowed(hz) ? hz : DEFAULT_HZ;
    }

    // Which side of the receiver's crossover a speaker plays: the one rule the render and the level model share.
    public static CrossoverType side(SpeakerAcoustics acoustics, boolean subwooferLinked) {
        if (acoustics.isFullRange()) return subwooferLinked ? CrossoverType.HIGH_PASS : CrossoverType.NONE;
        if (!acoustics.isBassManaged()) return CrossoverType.NONE;
        if (acoustics.isSubwoofer()) return CrossoverType.LOW_PASS;
        return subwooferLinked ? CrossoverType.HIGH_PASS : CrossoverType.NONE;
    }

    // The frequency of that side's filter: full-range cabinets and subwoofers split no higher than their maximum.
    public static double splitHz(AcousticsData data, SpeakerAcoustics acoustics, int hz) {
        double split = orDefault(hz);
        if (acoustics.isFullRange()) return Math.min(split, data.fullRangeCrossoverMaxHz());
        double cap = data.kinds().of(acoustics).crossoverMaxHz;
        return cap > 0.0 ? Math.min(split, cap) : split;
    }

    // A speaker as its receiver plays it, before its placement: on the crossover's side for the link, at the frequency
    // its kind allows, with its voicing peaks. The planner and the delivery bound both take it.
    public static Part part(AcousticsData data, SpeakerAcoustics acoustics, boolean subwooferLinked, int crossoverHz) {
        KindSpec kind = data.kinds().of(acoustics);
        CrossoverType side = side(acoustics, subwooferLinked);
        double split = side == CrossoverType.NONE ? 0.0 : splitHz(data, acoustics, crossoverHz);
        return Part.of(kind).crossed(side, split).withCharacterPeaks(kind.characterPeaks(subwooferLinked));
    }

    // The receiver's crossover on a speaker, at the frequency its kind allows: the audio's and the model's.
    public static FilterChain matched(AcousticsData data, SpeakerAcoustics acoustics, boolean subwooferLinked,
                                      double rate, int hz) {
        double split = splitHz(data, acoustics, hz);
        return switch (side(acoustics, subwooferLinked)) {
            case HIGH_PASS -> Crossover.highPass(rate, split);
            case LOW_PASS -> Crossover.lowPass(rate, split);
            default -> FilterChain.FLAT;
        };
    }
}
