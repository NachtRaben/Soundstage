package com.nachtraben.soundstage.core;

// When a client starts a receiver's speakers again together, and from where: the rules it applies to each audio packet.
public final class ReceiverRestart {
    public static final long MIN_STARVED_MILLIS = 60;
    public static final int MIN_LEAD_GROWTH_FRAMES = 5;
    public static final long REBUILD_STARVED_MILLIS = 1000;

    private ReceiverRestart() {}

    // A gap the server reported, a wait longer than the lead covers, a second run dry at the edge, or a lead the
    // arrivals have outgrown while the speakers ran dry.
    public static boolean due(boolean resumedAfterGap, long sinceLastNanos, int leadFrames, long starvedMillis,
                              int recommendedLead) {
        if (resumedAfterGap || sinceLastNanos > leadFrames * AudibleClock.FRAME_NANOS) return true;
        if (starvedMillis >= REBUILD_STARVED_MILLIS) return true;
        return starvedMillis >= MIN_STARVED_MILLIS && recommendedLead >= leadFrames + MIN_LEAD_GROWTH_FRAMES;
    }

    // The restart resumes where the speakers had played to, unless that lies beyond what the ring can soon give.
    public static long resumeFloor(long sequence, long played, long floor, long highest, int leadFrames) {
        return sequence != 0 && played > floor && played <= highest + leadFrames ? played : floor;
    }

    // Frames held from the floor up, or the whole ring once the floor has fallen out of it.
    public static long ready(long floor, long lowest, long highest, int held) {
        return floor >= lowest ? highest - floor + 1 : held;
    }
}
