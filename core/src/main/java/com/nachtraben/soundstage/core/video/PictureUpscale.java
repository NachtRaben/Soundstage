package com.nachtraben.soundstage.core.video;

public final class PictureUpscale {

    public static final double MIN_SCALE = 1.25;

    public static final double MAX_SCALE = 2.0;

    public static final long MAX_PIXELS = 1920L * 1080L;

    public static final int MAX_SIDE = 1920;

    private PictureUpscale() {}

    public static long output(int pictureWidth, int pictureHeight, int cellsWide, int cellsHigh) {
        if (pictureWidth <= 0 || pictureHeight <= 0 || cellsWide <= 0 || cellsHigh <= 0) {
            return pack(pictureWidth, pictureHeight);
        }
        double wanted = Math.min((double) cellsWide * DisplayResolution.LINES_PER_BLOCK / pictureWidth,
                (double) cellsHigh * DisplayResolution.LINES_PER_BLOCK / pictureHeight);
        double scale = Math.min(wanted, MAX_SCALE);
        double area = (double) pictureWidth * pictureHeight;
        scale = Math.min(scale, Math.sqrt(MAX_PIXELS / area));
        scale = Math.min(scale, (double) MAX_SIDE / Math.max(pictureWidth, pictureHeight));
        if (scale < MIN_SCALE) return pack(pictureWidth, pictureHeight);
        int width = (int) Math.min(MAX_SIDE, Math.round(pictureWidth * scale));
        int height = (int) Math.min(MAX_SIDE, Math.round(pictureHeight * scale));
        return pack(width, height);
    }

    public static long pack(int width, int height) {
        return ((long) width << 32) | (height & 0xFFFFFFFFL);
    }

    public static int width(long packed) {
        return (int) (packed >>> 32);
    }

    public static int height(long packed) {
        return (int) packed;
    }
}
