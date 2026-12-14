package com.nachtraben.soundstage.core;

// A source told to start at a device time reads, until then, the offset it will start from: that is no position yet.
// Its readings count from its start on; until one comes, where it starts and when stand in for them.
public final class ScheduledStart {
    private volatile long startClockNanos = Long.MIN_VALUE;

    public void schedule(long startClockNanos) {
        this.startClockNanos = startClockNanos;
    }

    public boolean started(long readingClockNanos) {
        return readingClockNanos >= startClockNanos;
    }
}
