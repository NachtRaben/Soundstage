package com.nachtraben.soundstage.core;

// When a client gives up what it holds of a receiver: nothing came for longer than its ring keeps while out of every
// speaker's earshot, or the receiver numbered its sound afresh while this client was not listening.
public final class ReceiverContact {

    public static final long EXPIRE_NANOS = PcmRing.RETAINED_FRAMES * AudibleClock.FRAME_NANOS;

    // Nothing heard for this long: the receiver is stopped or paused, and its speakers need no voice until it plays.
    public static final long IDLE_NANOS = 1_000_000_000L;

    private ReceiverContact() {}

    public static boolean idle(long lastHeardNanos, long nowNanos) {
        return nowNanos - lastHeardNanos > IDLE_NANOS;
    }

    // The signal lamp: lit while this client is receiving the receiver's sound, not merely holding what came before.
    public static boolean receiving(boolean holdsSound, long lastHeardNanos, long nowNanos) {
        return holdsSound && !idle(lastHeardNanos, nowNanos);
    }

    // Silence alone never expires a receiver: one paused beside its listener keeps its place however long it waits.
    public static boolean silent(long lastHeardNanos, long nowNanos) {
        return nowNanos - lastHeardNanos > EXPIRE_NANOS;
    }

    // Within a speaker's reach (its range and the delivery margin), the server sends this listener its sound.
    public static boolean inEarshot(double x, double y, double z, int speakerX, int speakerY, int speakerZ,
            double reach) {
        double dx = speakerX + 0.5 - x;
        double dy = speakerY + 0.5 - y;
        double dz = speakerZ + 0.5 - z;
        return dx * dx + dy * dy + dz * dz < reach * reach;
    }

    // A frame further below the lowest held than the ring keeps is a new numbering, never a late arrival.
    public static boolean renumbered(long sequence, long lowestHeld) {
        return lowestHeld >= 0 && sequence < lowestHeld - PcmRing.RETAINED_FRAMES;
    }
}
