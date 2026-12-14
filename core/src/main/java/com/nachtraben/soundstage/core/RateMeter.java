package com.nachtraben.soundstage.core;

// Bytes a second through one point: each window of at least a second gives a rate, averaged with the one before it.
// One thread uses it at a time.
public final class RateMeter {
    public static final long WINDOW_NANOS = 1_000_000_000L;
    private static final long NEVER = Long.MIN_VALUE;

    private long bytes;
    private long since = NEVER;
    private long perSecond;

    public void add(long count) {
        bytes += count;
    }

    // The first call opens a window, leaving out what was added before it; a later one closes it once it has lasted.
    public void measure(long nowNanos) {
        if (since == NEVER) {
            since = nowNanos;
            bytes = 0;
            return;
        }
        long elapsed = nowNanos - since;
        if (elapsed < WINDOW_NANOS) return;
        long now = Math.round(bytes * 1e9 / elapsed);
        perSecond = perSecond == 0 ? now : (perSecond + now) / 2;
        bytes = 0;
        since = nowNanos;
    }

    public long perSecond() {
        return perSecond;
    }
}
