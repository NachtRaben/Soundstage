package com.nachtraben.soundstage.core.video;

import java.util.Arrays;

// One receiver's pictures on their way to the screen. Pictures dropped while it catches up after a start, a seek, a
// pause or looking away are counted apart from those missed in steady play.
public final class PicturePacing {
    // The clock moving this much more or less than real time between two frames is a jump, as a seek makes.
    static final double JUMP_MILLIS = 100;
    // A picture shown within this of its time means the pictures have caught up.
    static final double ON_TIME_MILLIS = 50;
    private static final int SPACINGS = 15;
    // A screen not drawn for this long is looked away from or hidden: what is passed over meanwhile is not missed.
    static final long NOT_DRAWN_NANOS = 50_000_000L;

    private final DecodeMetrics metrics;
    private final long[] spacings = new long[SPACINGS];
    private final long[] sorted = new long[SPACINGS];
    private int spacingCount;
    private int spacingAt;
    private boolean catchingUp = true;
    private long passedOverSeen;
    private long lastFrameNanos;
    private double lastClockMillis = Double.NaN;
    private long shownAtNanos;
    private boolean anyShown;
    private long lastShownMillis = Long.MIN_VALUE;

    public PicturePacing(DecodeMetrics metrics) {
        this.metrics = metrics;
    }

    public void reset() {
        catchingUp = true;
        anyShown = false;
        lastShownMillis = Long.MIN_VALUE;
        lastClockMillis = Double.NaN;
    }

    // A new presenter: its count of passed-over pictures starts from zero.
    public void newCounts() {
        passedOverSeen = 0;
    }

    public void frame(long nowNanos, double clockMillis) {
        if (!Double.isNaN(lastClockMillis) && !Double.isNaN(clockMillis)) {
            double drift = clockMillis - lastClockMillis - (nowNanos - lastFrameNanos) / 1e6;
            if (Math.abs(drift) > JUMP_MILLIS) {
                catchingUp = true;
                anyShown = false;
            }
            // A clock held still, as in a pause, loses nothing, but the picture up meanwhile is not a hold.
            if (clockMillis == lastClockMillis && nowNanos != lastFrameNanos) anyShown = false;
        }
        lastClockMillis = clockMillis;
        lastFrameNanos = nowNanos;
    }

    // `passedOverTotal` is the presenter's running count of pictures passed over; returns how many since the last call.
    public long passedOver(long passedOverTotal, long nowNanos) {
        if (nowNanos - lastFrameNanos > NOT_DRAWN_NANOS) {
            catchingUp = true;
            anyShown = false;
        }
        long count = passedOverTotal - passedOverSeen;
        passedOverSeen = passedOverTotal;
        if (count <= 0) return 0;
        if (catchingUp) metrics.caughtUp(count);
        else metrics.missed(count);
        return count;
    }

    public void shown(long nowNanos, long ptsMillis, double clockMillis) {
        if (lastShownMillis != Long.MIN_VALUE && ptsMillis > lastShownMillis) {
            spacings[spacingAt] = ptsMillis - lastShownMillis;
            spacingAt = (spacingAt + 1) % SPACINGS;
            spacingCount = Math.min(SPACINGS, spacingCount + 1);
        }
        lastShownMillis = ptsMillis;
        if (!Double.isNaN(clockMillis) && clockMillis - ptsMillis <= ON_TIME_MILLIS) catchingUp = false;
        double hold = anyShown && !catchingUp ? (nowNanos - shownAtNanos) / 1e6 : Double.NaN;
        metrics.shown(hold, frameMillis());
        shownAtNanos = nowNanos;
        anyShown = true;
    }

    // The film's own frame time from the spacing of its pictures' times; a missing picture skews one spacing only.
    public double frameMillis() {
        if (spacingCount == 0) return Double.NaN;
        System.arraycopy(spacings, 0, sorted, 0, spacingCount);
        Arrays.sort(sorted, 0, spacingCount);
        return sorted[spacingCount / 2];
    }
}
