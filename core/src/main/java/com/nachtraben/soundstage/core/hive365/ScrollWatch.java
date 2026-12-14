package com.nachtraben.soundstage.core.hive365;

// Tells when a list was scrolled since it was last looked at, and for one look more after, since the layout shows
// the new rows a frame later than the offset moves.
public final class ScrollWatch {
    private float recent = Float.NaN;
    private float top = Float.NaN;
    private boolean settling;

    // Offsets are NaN when a list is not on show. True on the look that sees a move and on the one after it.
    public boolean moved(float recentOffset, float topOffset) {
        boolean changed = differs(recent, recentOffset) || differs(top, topOffset);
        recent = recentOffset;
        top = topOffset;
        boolean out = changed || settling;
        settling = changed;
        return out;
    }

    public void reset() {
        recent = Float.NaN;
        top = Float.NaN;
        settling = false;
    }

    // A list that appears or goes is a change of page, which the caller's own checks already see.
    private static boolean differs(float was, float now) {
        return !Float.isNaN(was) && !Float.isNaN(now) && Math.abs(was - now) > 0.01f;
    }
}
