package com.nachtraben.soundstage.core.video;

// Whether a run that passes its picture on, or makes a copy, should start again as the viewers change.
public final class PassWatch {

    // A change in what the viewers can decode is acted on only after it has lasted this long: a restart starts the
    // picture again for everyone watching, so a player walking past must not cause one.
    public static final long HOLD_NANOS = 10_000_000_000L;

    private static final long NONE = Long.MIN_VALUE;

    private boolean passes;
    private boolean pictureless;
    private long differingSince = NONE;

    // A run has started: it passes the picture on or copies it, or shows none, as when a copy was refused.
    public synchronized void startRun(boolean passes, boolean pictureless) {
        this.passes = passes;
        this.pictureless = pictureless;
        differingSince = NONE;
    }

    // A pass that must become a copy changes after HOLD_NANOS unbroken, a run with no picture once any can be made.
    // A copy never goes back to passing within the track, so a viewer going in and out cannot restart the room.
    public synchronized boolean changed(boolean passPossible, boolean picturePossible, long nowNanos) {
        if (pictureless) {
            differingSince = NONE;
            return picturePossible;
        }
        if (!passes || passPossible) {
            differingSince = NONE;
            return false;
        }
        if (differingSince == NONE) differingSince = nowNanos;
        return nowNanos - differingSince >= HOLD_NANOS;
    }
}
