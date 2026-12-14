package com.nachtraben.soundstage.core.video;

// When a picture stopped for not keeping up tries again within its run or track: 30 s after the first stop, then twice
// as long after each try that stops again, up to ten minutes. A try that plays on for KEPT_UP_NANOS ends the backoff.
public final class SlowRetry {

    public static final long FIRST_NANOS = 30_000_000_000L;
    // A failed try costs about half a minute of a lagging picture, so ten minutes apart is at most 5% of the time.
    public static final long LONGEST_NANOS = 10L * 60 * 1_000_000_000L;
    // Well past the 20 s warm-up and two judged windows a try needs before it can stop again.
    public static final long KEPT_UP_NANOS = 2L * 60 * 1_000_000_000L;

    private int tries;
    private boolean waiting;
    private long stoppedAt;
    private long triedAt;

    public synchronized void stopped(long now) {
        if (tries > 0 && now - triedAt >= KEPT_UP_NANOS) tries = 0;
        waiting = true;
        stoppedAt = now;
    }

    // How long the stop now waiting lasts before its try.
    public synchronized long waitNanos() {
        return Math.min(LONGEST_NANOS, FIRST_NANOS << Math.min(tries, 8));
    }

    // Whether the stop now waiting has waited long enough, without starting its try.
    public synchronized boolean ready(long now) {
        return waiting && now - stoppedAt >= waitNanos();
    }

    public synchronized boolean due(long now) {
        if (!ready(now)) return false;
        waiting = false;
        tries++;
        triedAt = now;
        return true;
    }

    public synchronized void fresh() {
        tries = 0;
        waiting = false;
    }
}
