package com.nachtraben.soundstage.core.dsp;

import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.KindResponse;
import com.nachtraben.soundstage.core.acoustics.model.KindSpec;
import com.nachtraben.soundstage.core.acoustics.model.Part.CrossoverType;

public final class SpeakerVoicing {
    private SpeakerVoicing() {}

    public static FilterChain forSpeaker(AcousticsData data, SpeakerAcoustics acoustics, boolean subwooferLinked,
                                         double rate, int crossoverHz) {
        FilterChain base = SpeakerCrossovers.matched(data, acoustics, subwooferLinked, rate, crossoverHz);
        KindSpec kind = data.kinds().of(acoustics);
        return base.then(KindResponse.filters(kind, rate,
                keepsNaturalHighPass(data, acoustics, subwooferLinked, crossoverHz),
                kind.characterPeaks(subwooferLinked)));
    }

    // Whether the speaker's samples carry its kind's own high-pass, or a receiver's high-pass above it took its place.
    public static boolean keepsNaturalHighPass(AcousticsData data, SpeakerAcoustics acoustics, boolean subwooferLinked,
                                               int crossoverHz) {
        double split = SpeakerCrossovers.splitHz(data, acoustics, crossoverHz);
        CrossoverType side = SpeakerCrossovers.side(acoustics, subwooferLinked);
        return !data.kinds().of(acoustics).skipsNaturalHighPass(side, split);
    }
}
