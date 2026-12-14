package com.nachtraben.soundstage.core;

import java.util.function.LongFunction;

// A receiver's two VU needles over its ring of heard frames. The coils are traced on the audio's clock when something
// asks, so a needle seen at any frame rate stands where the sound put it; with nothing heard they fall on their own.
public final class ReceiverNeedles {
    private static final long NONE = Long.MIN_VALUE;

    private final RingWalk walk = new RingWalk();
    private final VuMeter leftCoil = new VuMeter();
    private final VuMeter rightCoil = new VuMeter();
    private final TraceBuffer leftTrace = new TraceBuffer(PcmRing.RETAINED_FRAMES);
    private final TraceBuffer rightTrace = new TraceBuffer(PcmRing.RETAINED_FRAMES);
    private long traced = NONE;
    private long fallingSince = NONE;
    private float left;
    private float right;

    // Moves both needles to the heard position (negative when nothing is heard), at nanos on the receivers' clock.
    public synchronized void show(double heard, long nanos, LongFunction<byte[]> ring) {
        trace(heard, ring);
        if (heard >= 0 && traced != NONE && heard < traced + 1 && leftTrace.frame((long) Math.floor(heard)) != null) {
            fallingSince = NONE;
            left = leftTrace.sample(heard);
            right = rightTrace.sample(heard);
            return;
        }
        if (fallingSince != NONE) {
            double seconds = (nanos - fallingSince) / 1e9;
            leftCoil.fall(seconds);
            rightCoil.fall(seconds);
        }
        fallingSince = nanos;
        left = leftCoil.deflection();
        right = rightCoil.deflection();
    }

    public synchronized float left() {
        return left;
    }

    public synchronized float right() {
        return right;
    }

    // The sound starts over: what was traced no longer belongs to the frames the ring will hold.
    public synchronized void startOver() {
        walk.reset();
        leftTrace.clear();
        rightTrace.clear();
        traced = NONE;
    }

    private void trace(double heard, LongFunction<byte[]> ring) {
        // A fresh start keeps the coils where they stand: a needle never jumps, and the warm-up settles them.
        if (!walk.advance(heard)) return;
        long last = NONE;
        for (long sequence = walk.from(); sequence <= walk.through(); sequence++) {
            byte[] stereo = ring.apply(sequence);
            if (stereo == null) continue;
            leftTrace.record(sequence, leftCoil.trace(stereo, 0));
            rightTrace.record(sequence, rightCoil.trace(stereo, 1));
            last = sequence;
        }
        if (last == NONE) return;
        walk.done(last);
        traced = last;
    }
}
