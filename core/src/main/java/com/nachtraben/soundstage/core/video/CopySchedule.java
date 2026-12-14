package com.nachtraben.soundstage.core.video;

// Which decoded pictures a copy encodes, and which start a keyframe: at most 30 a second on a fixed grid, a keyframe
// first and then once 1.9 s have passed, so a viewer who joins waits under two seconds for a picture.
public final class CopySchedule {

    public enum Take {
        SKIP,
        PICTURE,
        KEYFRAME
    }

    public static final long SPACING_NANOS = 1_000_000_000L / 30;
    public static final long KEYFRAME_NANOS = 1_900_000_000L;
    // Container times are rounded, so a 30 fps picture may come a little before its slot.
    static final long TOLERANCE_NANOS = 2_000_000L;
    // A picture this far before the last one taken is a new start (a seek or a broken timeline), not a late one.
    static final long BACKWARDS_NANOS = 1_000_000_000L;

    private long slotNanos = Long.MIN_VALUE;
    private long keyNanos = Long.MIN_VALUE;
    private long lastNanos = Long.MIN_VALUE;

    public Take take(long ptsNanos) {
        if (lastNanos != Long.MIN_VALUE && ptsNanos < lastNanos - BACKWARDS_NANOS) restart();
        if (slotNanos != Long.MIN_VALUE && ptsNanos + TOLERANCE_NANOS < slotNanos) return Take.SKIP;
        slotNanos = slotNanos == Long.MIN_VALUE || ptsNanos - slotNanos >= SPACING_NANOS
                ? ptsNanos + SPACING_NANOS : slotNanos + SPACING_NANOS;
        lastNanos = ptsNanos;
        if (keyNanos == Long.MIN_VALUE || ptsNanos - keyNanos + TOLERANCE_NANOS >= KEYFRAME_NANOS) {
            keyNanos = ptsNanos;
            return Take.KEYFRAME;
        }
        return Take.PICTURE;
    }

    public void restart() {
        slotNanos = Long.MIN_VALUE;
        keyNanos = Long.MIN_VALUE;
        lastNanos = Long.MIN_VALUE;
    }
}
