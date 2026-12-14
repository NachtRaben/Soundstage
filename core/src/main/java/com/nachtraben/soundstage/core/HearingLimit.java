package com.nachtraben.soundstage.core;

import java.util.List;

public final class HearingLimit {

    public static final int MAX_RECEIVERS = 32;

    private HearingLimit() {
    }

    public static boolean inReach(double x, double y, double z, List<SpeakerId> emitters, double reach) {
        double reachSqr = reach * reach;
        for (SpeakerId emitter : emitters) {
            double dx = emitter.x() + 0.5 - x;
            double dy = emitter.y() + 0.5 - y;
            double dz = emitter.z() + 0.5 - z;
            if (dx * dx + dy * dy + dz * dz <= reachSqr) return true;
        }
        return false;
    }

    public static boolean admits(boolean alreadyHeld, int held) {
        return alreadyHeld || held < MAX_RECEIVERS;
    }
}
