package com.nachtraben.soundstage.core;

// Time that stands still while the game is paused, so a receiver's timing carries on from where the pause began.
// The game's own thread reports the pause; a pause no other thread happened to read through still holds.
public final class HeldClock {

    private boolean held;
    private long heldSince;
    private long heldTotal;

    public synchronized void observe(long nanos, boolean paused) {
        if (paused && !held) {
            held = true;
            heldSince = nanos;
        } else if (!paused && held) {
            held = false;
            heldTotal += Math.max(0L, nanos - heldSince);
        }
    }

    public synchronized long now(long nanos) {
        return (held ? Math.min(heldSince, nanos) : nanos) - heldTotal;
    }
}
