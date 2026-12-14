package com.nachtraben.soundstage.core.video;

// Viewed while a display watches, kept from a second after the last one so a quick return decodes what arrived, then
// released: what this client tells the server of a receiver's pictures, and whether it decodes them. Main thread.
public final class WatchState {
    public static final long SEEN_WINDOW_NANOS = 1_000_000_000L;
    public static final long KEEP_NANOS = 10_000_000_000L;
    public static final long REWATCH_NANOS = 2_000_000_000L;
    // The server drops watch messages past its budget, so each new state is said again this often, this many times.
    public static final long REPEAT_NANOS = 1_000_000_000L;
    public static final int REPEATS = 2;

    public enum Phase { VIEWED, KEPT, RELEASED }

    private Watching told;
    private long toldNanos;
    private volatile long lastSeenNanos;
    private boolean drawn;
    private boolean fedUntold;
    private boolean gaveUp;
    private int repeatsLeft;

    // Seen from the start: a receiver made again while its server still sends takes the units that come with START.
    public WatchState(long nowNanos) {
        lastSeenNanos = nowNanos;
    }

    public boolean seen(long nowNanos) {
        return nowNanos - lastSeenNanos < SEEN_WINDOW_NANOS;
    }

    // Viewed while decoding goes on; kept only once a display watched it and while what it holds is still wanted.
    public Phase phase(long nowNanos) {
        long since = nowNanos - lastSeenNanos;
        if (since < SEEN_WINDOW_NANOS) return Phase.VIEWED;
        return drawn && !gaveUp && since < SEEN_WINDOW_NANOS + KEEP_NANOS ? Phase.KEPT : Phase.RELEASED;
    }

    public boolean drawn() {
        return drawn;
    }

    // A unit arrived before anything was said: the server sends unasked, so leaving unseen must still say stop.
    public void fed() {
        if (told == null) fedUntold = true;
    }

    // What the keep held could not be kept: everything goes now, as at the keep's end.
    public void giveUp() {
        gaveUp = true;
    }

    // A display asked for the picture again within the frame it was already given.
    public void glimpsed(long nowNanos) {
        lastSeenNanos = nowNanos;
    }

    // A display watching it drew the receiver; true when it comes back, so what it showed is not current.
    public boolean drawnBy(long nowNanos) {
        boolean returning = !seen(nowNanos) || !drawn;
        lastSeenNanos = nowNanos;
        drawn = true;
        gaveUp = false;
        return returning;
    }

    // Once a tick, what to say or null: viewing while viewed, kept after a view, stopped once released or while
    // the picture is held back here (`held`); a new state, or a watch the server seems to have lost, is said again.
    public Watching tick(long nowNanos, boolean active, boolean runs, boolean noticed, long lastUnitNanos,
                         boolean held) {
        Watching say = wanted(nowNanos, active, runs, noticed, lastUnitNanos, held);
        if (say != null || told == null || repeatsLeft <= 0 || nowNanos - toldNanos < REPEAT_NANOS) return say;
        repeatsLeft--;
        return told;
    }

    private Watching wanted(long nowNanos, boolean active, boolean runs, boolean noticed, long lastUnitNanos,
                            boolean held) {
        Phase phase = phase(nowNanos);
        if (held || phase == Phase.RELEASED) {
            boolean sent = told != null && told.sent() || told == null && fedUntold;
            return sent ? Watching.STOPPED : null;
        }
        if (phase == Phase.KEPT) return told == Watching.VIEWING ? Watching.KEPT : null;
        boolean say = told != Watching.VIEWING || unheard(nowNanos, runs, noticed, lastUnitNanos);
        return drawn && active && say ? Watching.VIEWING : null;
    }

    // The server may drop a watch when many come at once: a running stream that sends nothing is asked again.
    private boolean unheard(long nowNanos, boolean runs, boolean noticed, long lastUnitNanos) {
        return !noticed && runs && nowNanos - Math.max(toldNanos, lastUnitNanos) > REWATCH_NANOS;
    }

    // What was said; true when it had said stop, so what the client held from before is stale.
    public boolean said(Watching state, long nowNanos) {
        boolean stale = told == Watching.STOPPED;
        if (state != told) repeatsLeft = REPEATS;
        told = state;
        toldNanos = nowNanos;
        return stale;
    }
}
