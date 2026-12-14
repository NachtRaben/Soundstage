package com.nachtraben.soundstage.core.video;

import java.util.function.BooleanSupplier;

// One receiver's picture against the decoders the player has switched on: whether set-up is needed and which decoder
// the pages name.
public final class DecoderChoices {

    private DecoderChoices() {
    }

    // A playing picture needs set-up when no decoder that is on can show it, or this computer couldn't keep up.
    public static boolean setupNeeded(boolean playing, boolean tooSlow, BooleanSupplier decodes) {
        return playing && (tooSlow || !decodes.getAsBoolean());
    }

    // The pages name no decoder while set-up is needed, so they never say one is decoding when none can.
    public static String named(boolean setupNeeded, String decoder) {
        return setupNeeded || decoder == null ? "" : decoder;
    }
}
