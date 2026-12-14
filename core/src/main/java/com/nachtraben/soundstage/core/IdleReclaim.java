package com.nachtraben.soundstage.core;

public final class IdleReclaim {

    private IdleReclaim() {}

    public static final long TIMEOUT_MILLIS = 10 * 60 * 1000L;

    public enum Decision {
        ACTIVE,
        WAITING,
        RECLAIM
    }

    // A receiver someone has open is in use, paused or not: its page still shows and changes its queue.
    public static Decision decide(boolean hasTrack, boolean paused, boolean viewed, long idleSinceMillis, long now) {
        if (hasTrack && !paused || viewed) {
            return Decision.ACTIVE;
        }
        long idleFor = now - idleSinceMillis;
        return idleFor >= TIMEOUT_MILLIS ? Decision.RECLAIM : Decision.WAITING;
    }
}
