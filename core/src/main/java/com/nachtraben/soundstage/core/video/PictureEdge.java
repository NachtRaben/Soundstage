package com.nachtraben.soundstage.core.video;

public final class PictureEdge {

    public static final int UNIT = 4096;
    public static final int NONE = packed(0.5, 0.5);
    private static final int LIMIT = 7 * UNIT;

    private PictureEdge() {
    }

    // Where a corner lies across a frame, 0 to 1 edge to edge, carried in a vertex's light pair for the shader's fade.
    public static int packed(double x, double y, DisplayLayout.Rect frame) {
        if (frame.width() <= 0 || frame.height() <= 0) return NONE;
        return packed((x - frame.x()) / frame.width(), (y - frame.y()) / frame.height());
    }

    public static int packed(double across, double up) {
        return (scaled(across) & 0xFFFF) | (scaled(up) << 16);
    }

    public static double across(int packed) {
        return (short) packed / (double) UNIT;
    }

    public static double up(int packed) {
        return (packed >> 16) / (double) UNIT;
    }

    private static int scaled(double t) {
        return (int) Math.round(Math.max(-LIMIT, Math.min(LIMIT, t * UNIT)));
    }
}
