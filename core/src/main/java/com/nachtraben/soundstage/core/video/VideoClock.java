package com.nachtraben.soundstage.core.video;

public final class VideoClock {

    public static final long HEARTBEAT_LAG_MILLIS = 300;

    public static final long HEARD_BEHIND_LIMIT_MILLIS = 5000;

    public static final long HEARD_AHEAD_LIMIT_MILLIS = 500;

    public static final long TRANSITION_NANOS = 3_000_000_000L;

    public static final long HEARD_FRESH_NANOS = 1_000_000_000L;
    // Heartbeats come every half second; past this a silent server is taken to have stopped where it was.
    public static final long SERVER_CARRY_MILLIS = 1000;

    private enum Heard { NOTHING, FOLLOWING, HOLDING }

    private final long offsetMillis;

    private long generationStartNanos;

    private boolean haveHeartbeat;
    private long heartbeatMillis;
    private boolean heartbeatPaused;
    private long heartbeatNanos;

    private Heard heard = Heard.NOTHING;
    private double heardMillis;
    private long heardNanos;
    private boolean paused;
    private long pausedNanos;
    private double pausedMillis = Double.NaN;
    private boolean resuming;
    private long resumedNanos;
    // The clock as the render thread last read it, for the presenter's thread: written under the lock, read without it.
    private volatile int lineSeq;
    private volatile double lineMillis = Double.NaN;
    private volatile long lineNanos;
    private volatile boolean lineRuns;

    public VideoClock(long offsetMillis) {
        this.offsetMillis = offsetMillis;
    }

    public synchronized void start(long nowNanos) {
        generationStartNanos = nowNanos;
        haveHeartbeat = false;
        heard = Heard.NOTHING;
        resuming = false;
    }

    public synchronized void heartbeat(long trackMillis, boolean paused, long nowNanos) {
        haveHeartbeat = true;
        heartbeatMillis = trackMillis;
        heartbeatPaused = paused;
        heartbeatNanos = nowNanos;
    }

    // A game paused on this computer stops its sound and its server: the picture holds where it was, and on resuming
    // carries on from there with the sound, instead of following the server's heartbeat ahead of what was heard.
    public synchronized void paused(boolean nowPaused, long nowNanos) {
        if (nowPaused == paused) return;
        if (nowPaused) {
            pausedMillis = millisAt(nowNanos);
            pausedNanos = nowNanos;
        } else {
            heardNanos = resumed(heardNanos, nowNanos);
            heartbeatNanos = resumed(heartbeatNanos, nowNanos);
            generationStartNanos = resumed(generationStartNanos, nowNanos);
            resuming = true;
            resumedNanos = nowNanos;
        }
        paused = nowPaused;
    }

    public synchronized void heard(double trackMillis, long nowNanos) {
        if (paused) return;
        if (Double.isNaN(trackMillis)) {
            // The sound takes a moment to be heard again after a pause; until then the held position carries on.
            if (resuming && nowNanos - resumedNanos < HEARD_FRESH_NANOS) return;
            heard = Heard.NOTHING;
            return;
        }
        if (resuming) resuming = false;
        boolean transition = nowNanos - generationStartNanos < TRANSITION_NANOS;
        if (haveHeartbeat) {
            double server = serverMillisAt(nowNanos);
            boolean agrees = trackMillis >= server - HEARD_BEHIND_LIMIT_MILLIS
                    && trackMillis <= server + HEARD_AHEAD_LIMIT_MILLIS;
            heard = agrees ? Heard.FOLLOWING : transition ? Heard.HOLDING : Heard.NOTHING;
        } else {
            heard = transition ? Heard.HOLDING : Heard.FOLLOWING;
        }
        heardMillis = trackMillis;
        heardNanos = nowNanos;
    }

    public synchronized double millisAt(long nowNanos) {
        if (paused) return pausedMillis;
        if (heard != Heard.NOTHING && nowNanos - heardNanos <= HEARD_FRESH_NANOS) {
            if (heard == Heard.HOLDING) return Double.NaN;
            return heardMillis + millisBetween(heardNanos, nowNanos) + offsetMillis;
        }
        if (!haveHeartbeat) return Double.NaN;
        return serverMillisAt(nowNanos) - HEARTBEAT_LAG_MILLIS + offsetMillis;
    }

    // The server's position from its heartbeats, carried on at most SERVER_CARRY_MILLIS past the last one.
    public synchronized double serverMillis(long nowNanos) {
        if (!haveHeartbeat) return Double.NaN;
        if (heartbeatPaused) return heartbeatMillis;
        return heartbeatMillis + Math.min(millisBetween(heartbeatNanos, nowNanos), SERVER_CARRY_MILLIS);
    }

    // Render thread: `millis` is what it read at `nowNanos`; other threads go on from there with lineMillisAt.
    public synchronized void publish(long nowNanos, double millis) {
        boolean runs = !Double.isNaN(millis) && runs(nowNanos);
        lineSeq++;
        lineMillis = millis;
        lineNanos = nowNanos;
        lineRuns = runs;
        lineSeq++;
    }

    // Any thread, without the lock: the published clock carried on to `nowNanos`; NaN while it has none.
    public double lineMillisAt(long nowNanos) {
        while (true) {
            int seq = lineSeq;
            if ((seq & 1) != 0) {
                Thread.onSpinWait();
                continue;
            }
            double millis = lineMillis;
            long at = lineNanos;
            boolean runs = lineRuns;
            if (seq == lineSeq) return runs ? millis + millisBetween(at, nowNanos) : millis;
        }
    }

    // Whether the published clock moves with real time: false while paused, held or without a time.
    public boolean lineRuns() {
        return lineRuns;
    }

    private boolean runs(long nowNanos) {
        if (paused) return false;
        if (heard != Heard.NOTHING && nowNanos - heardNanos <= HEARD_FRESH_NANOS) return heard == Heard.FOLLOWING;
        return haveHeartbeat && !heartbeatPaused;
    }

    // A time taken before the pause moves on by the pause's length; one taken during it counts from the resume.
    private long resumed(long atNanos, long nowNanos) {
        return atNanos <= pausedNanos ? atNanos + (nowNanos - pausedNanos) : nowNanos;
    }

    private double serverMillisAt(long nowNanos) {
        return heartbeatPaused ? heartbeatMillis : heartbeatMillis + millisBetween(heartbeatNanos, nowNanos);
    }

    private static double millisBetween(long fromNanos, long toNanos) {
        return Math.max(0L, toNanos - fromNanos) / 1_000_000.0;
    }
}
