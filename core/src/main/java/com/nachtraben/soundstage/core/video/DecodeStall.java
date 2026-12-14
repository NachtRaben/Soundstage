package com.nachtraben.soundstage.core.video;

public final class DecodeStall {

    public static final long STALL_NANOS = 2_000_000_000L;
    public static final double STALL_CLOCK_MILLIS = 2000;

    private boolean waiting;
    private long sinceNanos;
    private double sinceClockMillis = Double.NaN;

    public void progressed() {
        waiting = false;
    }

    public boolean stalled(long nowNanos, double clockMillis, boolean keyframeWaiting) {
        if (!keyframeWaiting) {
            waiting = false;
            return false;
        }
        if (!waiting) {
            waiting = true;
            sinceNanos = nowNanos;
            sinceClockMillis = clockMillis;
            return false;
        }
        if (nowNanos - sinceNanos < STALL_NANOS) return false;
        if (Double.isNaN(sinceClockMillis) && !Double.isNaN(clockMillis)) {
            sinceClockMillis = clockMillis;
            sinceNanos = nowNanos;
            return false;
        }
        if (!Double.isNaN(clockMillis) && clockMillis - sinceClockMillis < STALL_CLOCK_MILLIS) return false;
        waiting = false;
        return true;
    }
}
