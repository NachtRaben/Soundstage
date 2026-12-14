package com.nachtraben.soundstage.core.video;

// Whether this computer's decoding keeps up with one receiver's pictures, judged picture by picture as each is ready,
// and whether a decoder given a keyframe ever gave a picture.
public final class DecodePace {
    // A picture this late is not shown, ITU-R BT.1359's limit for sound leading its picture.
    public static final long SHOW_LATE_MILLIS = 90;
    // The decoders may try several providers before the first picture, replaying the chunks to each: allow two seconds.
    public static final long WARM_NANOS = 2_000_000_000L;
    public static final long WARM_UP_NANOS = 20_000_000_000L;
    public static final long WINDOW_NANOS = 4_000_000_000L;
    public static final int MIN_JUDGED = 20;
    public static final double MIN_KEPT_UP_SHARE = 0.5;
    // Two short windows in a row ride out a brief stall, so a single slow stretch does not stop the picture.
    public static final int SHORT_WINDOWS = 2;

    private long firstPictureNanos;
    private long keyframeNanos;
    private boolean keyframeWaiting;
    private boolean pictured;
    private boolean windowOpen;
    private long windowStart;
    private long windowTotal;
    private int readied;
    private int late;
    private int shortWindows;
    private double share = Double.NaN;
    // When each unit reached this computer on the picture's clock, in arrival order, as the decoder's queue holds them.
    private static final int ARRIVALS = 1024;
    private final double[] arrivedAt = new double[ARRIVALS];
    private long arrived;

    public double lastShare() {
        return share;
    }

    public void newRun() {
        keyframeWaiting = false;
        pictured = false;
        restart();
    }

    // A new presenter counts from zero and waits for its own keyframe; a screen looked away from has nothing to judge.
    public void restart() {
        keyframeWaiting = false;
        windowOpen = false;
        shortWindows = 0;
        share = Double.NaN;
    }

    // Each unit handed to the decoder, at `atMillis` on the picture's clock (NaN: no clock yet).
    public void arrived(double atMillis) {
        arrivedAt[(int) (arrived++ % ARRIVALS)] = atMillis;
    }

    // Each picture as it is ready, at `atMillis` on the picture's clock, with `queued` units still waiting to decode.
    public void ready(double atMillis, double ptsMillis, int queued) {
        if (Double.isNaN(atMillis)) return;
        readied++;
        if (decoderLateMillis(atMillis, ptsMillis, queued) > SHOW_LATE_MILLIS) late++;
    }

    // How late a picture ready at `atMillis` is on the decoder's account: from its time, or from when the oldest unit
    // still waiting arrived if later. Nothing waiting, the decoder may have been waiting for the connection.
    public double decoderLateMillis(double atMillis, double ptsMillis, int queued) {
        if (queued <= 0) return 0;
        double from = ptsMillis;
        if (queued <= ARRIVALS && queued <= arrived) {
            double head = arrivedAt[(int) ((arrived - queued) % ARRIVALS)];
            if (!Double.isNaN(head)) from = Math.max(from, head);
        }
        return Math.max(0, atMillis - from);
    }

    public void keyframe(long nowNanos) {
        if (pictured || keyframeWaiting) return;
        keyframeWaiting = true;
        keyframeNanos = nowNanos;
    }

    public void picture(long nowNanos) {
        if (!pictured) firstPictureNanos = nowNanos;
        pictured = true;
        keyframeWaiting = false;
    }

    // True once when a keyframe went to the decoder and no picture came out within WARM_NANOS; the next keyframe
    // starts the wait again.
    public boolean warmFailed(long nowNanos) {
        if (!keyframeWaiting || nowNanos - keyframeNanos < WARM_NANOS) return false;
        keyframeWaiting = false;
        return true;
    }

    // Once a tick; `total` is the presenter's running count of pictures, skipped ones included. A window's share is of
    // the pictures ready in it, so pictures a slow game replaces before drawing are not judged.
    public boolean tooSlow(long nowNanos, long total) {
        if (!windowOpen) {
            open(nowNanos, total);
            return false;
        }
        if (nowNanos - windowStart < WINDOW_NANOS) return false;
        long judged = total - windowTotal;
        int ready = readied;
        int behind = late;
        open(nowNanos, total);
        if (judged < MIN_JUDGED || ready == 0) return false;
        share = 1.0 - (double) behind / ready;
        shortWindows = share < MIN_KEPT_UP_SHARE ? shortWindows + 1 : 0;
        return pictured && nowNanos - firstPictureNanos >= WARM_UP_NANOS
                && shortWindows >= SHORT_WINDOWS;
    }

    private void open(long nowNanos, long total) {
        windowOpen = true;
        windowStart = nowNanos;
        windowTotal = total;
        readied = 0;
        late = 0;
    }
}
