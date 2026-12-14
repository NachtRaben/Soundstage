package com.nachtraben.soundstage.core.video;

// How often a now-playing card steps: STEPS_PER_SECOND on average, vsync on or off, on whichever frames come.
public final class CardPace {
    public static final int STEPS_PER_SECOND = 30;
    public static final long GAP_NANOS = 1_000_000_000L / STEPS_PER_SECOND;

    private long lastNanos;
    private boolean stepped;

    // The first step is always due: nanoTime's origin is arbitrary, so no starting value is safely long ago.
    public boolean due(long nowNanos, long gapNanos) {
        return !stepped || longEnough(nowNanos - lastNanos, gapNanos);
    }

    // Each next step falls a whole gap after the last was due, so frames a little early never raise the rate.
    // After a stall of two gaps the pace starts again from now instead of catching up.
    public void stepped(long nowNanos, long gapNanos) {
        boolean onPace = stepped && gapNanos > 0 && nowNanos - lastNanos < 2 * gapNanos;
        lastNanos = onPace ? lastNanos + gapNanos : nowNanos;
        stepped = true;
    }

    // A frame up to an eighth of the gap early still steps, or vsync's jitter would skip it and halve the rate.
    private static boolean longEnough(long sinceNanos, long gapNanos) {
        return sinceNanos >= gapNanos - gapNanos / 8;
    }
}
