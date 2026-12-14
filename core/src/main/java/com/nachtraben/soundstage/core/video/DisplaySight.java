package com.nachtraben.soundstage.core.video;

// Whether a display the game draws is being watched: in view, seen from the front and not hidden behind blocks. One
// per display, on the client's main thread.
public final class DisplaySight {

    public static final long RECHECK_NANOS = 500_000_000L;
    public static final long HIDDEN_RECHECK_NANOS = 1_000_000_000L;
    // A display that was visible is hidden only after this many checks in a row find every point blocked, so a mob
    // or a player passing in front changes nothing.
    public static final int HIDDEN_AFTER = 2;
    // A result older than this says nothing about where the camera is now, so the next check alone decides.
    static final long FRESH_NANOS = 1_500_000_000L;

    public static final double RAY_SPACING = 2;
    public static final int MOST_RAYS = 25;
    // Points stay off the picture's edges, where a frame of blocks around the display would hide them.
    public static final double RAY_INSET = 0.25;

    private boolean viewed;
    private boolean checked;
    private boolean hidden;
    private int blocked;
    private long checkedNanos;
    private long nextCheckNanos;

    // This frame, before viewed(): `inSight` is in view and seen from the front. True when the rays are due, and
    // viewed() then waits for checked(); a check may take several frames.
    public boolean checkDue(boolean inSight, long nowNanos) {
        if (!inSight) {
            viewed = false;
            return false;
        }
        viewed = checked && !hidden;
        return !checked || nowNanos - nextCheckNanos >= 0;
    }

    public void checked(boolean allBlocked, long nowNanos) {
        boolean fresh = checked && nowNanos - checkedNanos <= FRESH_NANOS;
        if (!allBlocked) {
            blocked = 0;
            hidden = false;
        } else {
            blocked = fresh ? blocked + 1 : HIDDEN_AFTER;
            hidden = blocked >= HIDDEN_AFTER;
        }
        checked = true;
        checkedNanos = nowNanos;
        nextCheckNanos = nowNanos + (hidden ? HIDDEN_RECHECK_NANOS : RECHECK_NANOS);
        viewed = !hidden;
    }

    public boolean viewed() {
        return viewed;
    }

    // The points the rays aim at, as across-and-up pairs inside a picture of this size: a grid at most RAY_SPACING
    // apart, inset from the edges, thinned to MOST_RAYS. Returns how many pairs it wrote.
    public static int rayPoints(double width, double height, double[] out) {
        int across = steps(width);
        int up = steps(height);
        while (across * up > MOST_RAYS) {
            if (across >= up) across--;
            else up--;
        }
        int n = 0;
        for (int j = 0; j < up; j++) {
            for (int i = 0; i < across; i++) {
                out[2 * n] = place(i, across, width);
                out[2 * n + 1] = place(j, up, height);
                n++;
            }
        }
        return n;
    }

    private static int steps(double length) {
        double span = length - 2 * inset(length);
        return span <= 0 ? 1 : (int) Math.ceil(span / RAY_SPACING) + 1;
    }

    private static double inset(double length) {
        return Math.min(RAY_INSET, length / 4);
    }

    private static double place(int index, int count, double length) {
        if (count == 1) return length / 2;
        double inset = inset(length);
        return inset + (length - 2 * inset) * index / (count - 1);
    }
}
