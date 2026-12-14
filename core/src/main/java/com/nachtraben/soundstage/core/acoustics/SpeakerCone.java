package com.nachtraben.soundstage.core.acoustics;

// OpenAL cones stay neutral on every version; Soundstage shapes directivity in software.
public record SpeakerCone(float inner, float outer, float outerGain, float outerGainHf) {
    public static final SpeakerCone OMNI = new SpeakerCone(360.0f, 360.0f, 1.0f, 1.0f);
}
