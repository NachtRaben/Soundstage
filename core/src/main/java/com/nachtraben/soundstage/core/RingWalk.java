package com.nachtraben.soundstage.core;

// Which frames of a PcmRing a meter still has to read to reach the heard position: the ones since last time, or after a
// gap, a fresh start from the oldest frame the ring keeps. A receiver's needles and its level meter walk it this way.
public final class RingWalk {
    public static final int WARMUP_FRAMES = PcmRing.RETAINED_FRAMES - 1;

    private final int warmup;
    private long metered = Long.MIN_VALUE;
    private long from;
    private long through;
    private boolean restart;

    public RingWalk() {
        this(WARMUP_FRAMES);
    }

    // A walk whose fresh start reads only the last warmupFrames,
    // for a model that settles sooner or costs more per frame.
    public RingWalk(int warmupFrames) {
        warmup = Math.max(1, Math.min(WARMUP_FRAMES, warmupFrames));
    }

    // Takes the heard position; true when there are frames to read, from from() to through().
    public boolean advance(double audible) {
        if (audible < 0) return false;
        through = (long) Math.floor(audible) + 1;
        restart = metered == Long.MIN_VALUE
                || through - metered > warmup
                || metered - through > PcmRing.RETAINED_FRAMES;
        if (!restart && through <= metered) return false;
        from = restart ? through - warmup : metered + 1;
        return true;
    }

    public long from() {
        return from;
    }

    public long through() {
        return through;
    }

    // True when the frames to read start afresh, so what was kept of the earlier ones no longer applies.
    public boolean restart() {
        return restart;
    }

    public void reset() {
        metered = Long.MIN_VALUE;
    }

    // The last frame actually read.
    public void done(long last) {
        metered = last;
    }
}
