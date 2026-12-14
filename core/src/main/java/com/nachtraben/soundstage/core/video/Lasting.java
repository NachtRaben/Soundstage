package com.nachtraben.soundstage.core.video;

// A condition acted on only once it has held for a while without a break, so a passing change causes nothing.
public final class Lasting {
    private final long holdNanos;
    private long since = -1;

    public Lasting(long holdNanos) {
        this.holdNanos = holdNanos;
    }

    // True once the condition has held for the whole time; it then counts again from the next time it holds.
    public synchronized boolean held(boolean holds, long nowNanos) {
        if (!holds) {
            since = -1;
            return false;
        }
        if (since < 0) since = nowNanos;
        if (nowNanos - since < holdNanos) return false;
        since = -1;
        return true;
    }

    public synchronized void reset() {
        since = -1;
    }
}
