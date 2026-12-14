package com.nachtraben.soundstage.core;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;

// The one rule for how far from a receiver a player may use it: within RANGE blocks of it or of any of its speakers,
// playing or not, or wherever it is sending them its sound. A linked block is also within reach of itself.
public final class ControlReach {
    public static final int RANGE = 96;
    private static final double RANGE_SQ = (double) RANGE * RANGE;

    private ControlReach() {
    }

    // Each later question is asked only when the earlier ones refuse, so a nearby control costs one distance.
    public static boolean allows(double receiverDistanceSq, DoubleSupplier nearestSpeakerSq, BooleanSupplier heard) {
        return near(receiverDistanceSq) || near(nearestSpeakerSq.getAsDouble()) || heard.getAsBoolean();
    }

    public static boolean near(double distanceSq) {
        return distanceSq <= RANGE_SQ;
    }

    // A linked block: from within range of itself, or wherever its receiver may be used.
    public static boolean allowsMember(double memberDistanceSq, BooleanSupplier receiverAllows) {
        return near(memberDistanceSq) || receiverAllows.getAsBoolean();
    }
}
