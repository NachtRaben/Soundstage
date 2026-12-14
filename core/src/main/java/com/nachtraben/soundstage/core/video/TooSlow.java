package com.nachtraben.soundstage.core.video;

// One receiver's picture stopped on this computer for not keeping up, for the stream's run: the next run or a changed
// decoder choice tries again at once, and within the run it tries again on SlowRetry's schedule.
public final class TooSlow<K> {

    public enum Resume { NONE, CHOICE, RETRY }

    private final SlowStops<K> kept;
    private final K at;
    private SlowRetry retry = new SlowRetry();
    private volatile boolean stopped;
    private int choices;

    public TooSlow(SlowStops<K> kept, K at) {
        this.kept = kept;
        this.at = at;
    }

    public boolean stopped() {
        return stopped;
    }

    // A receiver made again within the run finds its stop and schedule kept; true when a stop ended with this run.
    public synchronized boolean newRun(int run, int choices) {
        SlowRetry held = kept.kept(at, choices, run);
        if (held != null) {
            retry = held;
            stopped = true;
            this.choices = choices;
            return false;
        }
        boolean ended = stopped;
        stopped = false;
        retry = new SlowRetry();
        return ended;
    }

    public synchronized void stop(long nowNanos, int run, int choices) {
        retry.stopped(nowNanos);
        this.choices = choices;
        stopped = true;
        kept.stopped(at, choices, run, retry);
    }

    // How long the stop now held waits before its try.
    public synchronized long waitNanos() {
        return retry.waitNanos();
    }

    // Once a tick, under the lock that guards `pace`: whether a stopped picture is tried again now, and why. A try
    // starts the pace's judgement over as a new run's, warm-up included.
    public synchronized Resume resume(long nowNanos, int choices, DecodePace pace) {
        if (!stopped) return Resume.NONE;
        Resume why;
        if (this.choices != choices) {
            retry.fresh();
            why = Resume.CHOICE;
        } else if (retry.due(nowNanos)) {
            why = Resume.RETRY;
        } else {
            return Resume.NONE;
        }
        kept.forget(at);
        stopped = false;
        pace.newRun();
        return why;
    }
}
