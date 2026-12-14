package com.nachtraben.soundstage.core;

public final class FrameRateEstimate {

    public static final double TIME_CONSTANT_SECONDS = 0.75;
    // A gap this long means nothing was drawn for a while; the next frames re-anchor rather than average it in.
    private static final double GAP_SECONDS = 1.0;
    private static final double MIN_FPS = 1.0;
    private static final double MAX_FPS = 1000.0;

    private long anchorFrame;
    private long anchorNanos;
    private boolean anchored;
    private boolean measured;
    private double framesPerSecond = 60.0;

    public double update(long frame, long nanos) {
        if (!anchored) {
            anchor(frame, nanos);
            return framesPerSecond;
        }
        long frames = frame - anchorFrame;
        if (frames == 0) return framesPerSecond;
        double elapsed = (nanos - anchorNanos) / 1e9;
        if (frames < 0 || elapsed <= 0 || elapsed > GAP_SECONDS) {
            anchor(frame, nanos);
            return framesPerSecond;
        }
        double rate = Math.max(MIN_FPS, Math.min(MAX_FPS, frames / elapsed));
        if (!measured) {
            measured = true;
            framesPerSecond = rate;
        } else {
            double alpha = 1.0 - Math.exp(-elapsed / TIME_CONSTANT_SECONDS);
            framesPerSecond += alpha * (rate - framesPerSecond);
        }
        anchor(frame, nanos);
        return framesPerSecond;
    }

    public double framesPerSecond() {
        return framesPerSecond;
    }

    private void anchor(long frame, long nanos) {
        anchorFrame = frame;
        anchorNanos = nanos;
        anchored = true;
    }
}
