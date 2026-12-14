package com.nachtraben.soundstage.core.link;

// A measured value every listener is sent changes at once, then at most once every windowTicks: readings within the
// window coalesce and the latest takes effect as it ends, so a block a clock toggles can't resend on every toggle.
public final class CoalescedChange {
    private final int windowTicks;
    private long takenAt;
    private boolean taken;
    private boolean waiting;

    public CoalescedChange(int windowTicks) {
        this.windowTicks = windowTicks;
    }

    // Whether measured, read at tick, replaces current now.
    public boolean take(int current, int measured, long tick) {
        if (measured == current) {
            waiting = false;
            return false;
        }
        if (taken && tick - takenAt < windowTicks) {
            waiting = true;
            return false;
        }
        waiting = false;
        taken = true;
        takenAt = tick;
        return true;
    }

    // A reading that differs waits for the window to end, so the caller measures again even if nothing nearby changes.
    public boolean waiting() {
        return waiting;
    }
}
