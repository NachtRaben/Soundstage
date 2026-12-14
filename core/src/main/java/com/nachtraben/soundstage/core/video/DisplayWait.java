package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.PlayState;

public final class DisplayWait {

    public static final long GRACE_NANOS = 3_000_000_000L;
    public static final long STALL_NANOS = 10_000_000_000L;
    public static final long BAR_CYCLE_NANOS = 900_000_000L;
    public static final int BARS = 5;
    public static final float BAR_LOW = 0.2f;
    private static final double[] BAR_LEAD = {0, 0.3, 0.6, 0.15, 0.45};

    private DisplayWait() {
    }

    public enum Shown { PICTURE, LOADING, CARD }

    // While anything a display plays waits, it shows the loading screen; else its picture, else the now-playing card.
    // A paused or stopped receiver waits for nothing: no sound or picture is coming.
    public static Shown shown(boolean track, PlayState play, boolean picture, boolean pictureBuffering) {
        boolean waiting = play == PlayState.LOADING || !picture && pictureBuffering && play != PlayState.PAUSED;
        if (track && waiting) return Shown.LOADING;
        return picture ? Shown.PICTURE : Shown.CARD;
    }

    public static boolean buffering(boolean pictureExpected, long sinceInfoNanos, boolean videoRunning,
                                    long sincePictureActivityNanos, boolean waitingForMemory) {
        if (!pictureExpected || waitingForMemory) return false;
        if (sinceInfoNanos < GRACE_NANOS) return true;
        return videoRunning && sincePictureActivityNanos < STALL_NANOS;
    }

    public static float barScale(long nanos, int bar) {
        long lead = (long) (BAR_LEAD[bar] * 1e9);
        long local = Math.floorMod(nanos + lead, 2 * BAR_CYCLE_NANOS);
        double phase = local < BAR_CYCLE_NANOS
                ? (double) local / BAR_CYCLE_NANOS
                : 2 - (double) local / BAR_CYCLE_NANOS;
        return (float) (BAR_LOW + (1 - BAR_LOW) * easeInOut(phase));
    }

    static double easeInOut(double x) {
        double lo = 0, hi = 1;
        for (int i = 0; i < 40; i++) {
            double t = (lo + hi) / 2;
            if (bezier(t, 0.42, 0.58) < x) lo = t;
            else hi = t;
        }
        double t = (lo + hi) / 2;
        return bezier(t, 0, 1);
    }

    private static double bezier(double t, double p1, double p2) {
        double u = 1 - t;
        return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
    }
}
