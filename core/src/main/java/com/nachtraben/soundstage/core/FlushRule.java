package com.nachtraben.soundstage.core;

// A queue of draws flushed once a frame at a point the game reaches: what becomes of draws still queued at the frame's
// end, and when the queue is given up because that point stopped coming while draws waited.
public final class FlushRule {
    // A third of a second at 60 frames: a skipped frame or a short burst is ridden out, a lost point costs little.
    public static final int GIVE_UP_FRAMES = 20;

    public enum Leftover {
        // Nothing was left.
        NONE,
        // Queued after this frame's flush: drawn at the next one.
        CARRY,
        // Queued after this frame's flush, where a late draw is wrong: dropped.
        SKIP,
        // No flush this frame: dropped, as the next frame queues its own.
        MISSED,
        // As MISSED, and the queue is given up: its draws go another way until reset().
        GIVEN_UP
    }

    private final boolean carryLate;
    private final int giveUpFrames;
    private boolean flushed;
    private int missed;
    private boolean givenUp;

    public FlushRule(boolean carryLate) {
        this(carryLate, GIVE_UP_FRAMES);
    }

    public FlushRule(boolean carryLate, int giveUpFrames) {
        this.carryLate = carryLate;
        this.giveUpFrames = giveUpFrames;
    }

    public void flushed() {
        flushed = true;
    }

    // Once a frame, after its flush point, with or without draws still queued.
    public Leftover endFrame(boolean waiting) {
        boolean ran = flushed;
        flushed = false;
        if (ran) {
            missed = 0;
            if (!waiting) return Leftover.NONE;
            return carryLate ? Leftover.CARRY : Leftover.SKIP;
        }
        if (!waiting) return Leftover.NONE;
        if (givenUp || ++missed < giveUpFrames) return Leftover.MISSED;
        givenUp = true;
        return Leftover.GIVEN_UP;
    }

    public boolean takesDraws() {
        return !givenUp;
    }

    public void reset() {
        flushed = false;
        missed = 0;
        givenUp = false;
    }
}
