package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.core.acoustics.Aim;
import net.minecraft.util.Mth;

// Where a speaker points, composed once for the drawing and the sound, so it never sounds where it does not point.
public final class SpeakerAim {
    private SpeakerAim() {}

    // The hinge: the kind's lean on its mount plus the hang top's tilt, within what the bracket allows.
    public static float hingePitch(SpeakerKind kind, SpeakerMount mount, float tilt) {
        float base = kind != null ? kind.basePitch(mount) : 0.0f;
        return Mth.clamp(base + tilt, Aim.MIN_PITCH, Aim.MAX_PITCH);
    }

    // The face: the hinge, then a hung box's own lean below it, which the drawing gives element by element.
    public static float facePitch(SpeakerKind kind, SpeakerMount mount, float tilt, int hangIndex) {
        float hinge = hingePitch(kind, mount, tilt);
        return kind != null && kind.run().hangs() ? hinge + LineArrayHang.sectionAimDegrees(hangIndex) : hinge;
    }
}
