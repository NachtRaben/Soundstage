package com.nachtraben.soundstage.core.video;

import java.util.Arrays;

// What a picture subtitle track may state before anything is read, allocated or looped on. The largest of a Blu-ray
// film's 4,028 display sets is 55 KB and its largest object 1215 by 156; a DVD subtitle packet holds at most 64 KB.
public final class PictureLimits {

    public static final int PGS_SAMPLE_BYTES = 512 * 1024;
    public static final int VOBSUB_SAMPLE_BYTES = 64 * 1024;
    public static final int MIN_CANVAS = 16;
    public static final int MAX_CANVAS_WIDTH = 4096;
    public static final int MAX_CANVAS_HEIGHT = 2304;
    public static final int MAX_OBJECT_PIXELS = 2_100_000;
    public static final int MAX_OBJECT_DATA = 1024 * 1024;
    public static final int MAX_OBJECTS_SHOWN = SubtitlePicture.MAX_PARTS;
    public static final int MAX_OBJECTS_PER_EPOCH = 64;
    public static final int MAX_PALETTES = 8;
    public static final int MAX_PALETTE_ENTRIES = SubtitlePicture.MAX_PALETTE;
    public static final int MAX_WINDOWS = 2;
    public static final int MAX_SEGMENTS_PER_SET = 256;
    public static final long MAX_EPOCH_BYTES = 8L * 1024 * 1024;
    public static final int MAX_CONTROL_SEQUENCES = 64;
    public static final int MAX_PRIVATE_BYTES = 4096;
    public static final int MAX_SETS_PER_SECOND = 30;
    public static final long MIN_PICTURE_MILLIS = 20;
    // A sign or a song's title may be held for minutes; past this a picture's time is taken as damaged.
    public static final long MAX_PICTURE_MILLIS = 600_000;
    // A track whose first samples all fail is damaged.
    public static final int BAD_SAMPLES_BEFORE_REFUSAL = 16;

    private PictureLimits() {
    }

    // The visible box of one decoded object placed on the canvas, copied out; null when nothing in it shows.
    static SubtitlePicture.Part crop(byte[] src, int stride, int sx, int sy, int sw, int sh, int x, int y,
                                     int[] palette, int canvasWidth, int canvasHeight) {
        if (x < 0) {
            sx -= x;
            sw += x;
            x = 0;
        }
        if (y < 0) {
            sy -= y;
            sh += y;
            y = 0;
        }
        sw = Math.min(sw, canvasWidth - x);
        sh = Math.min(sh, canvasHeight - y);
        if (sw <= 0 || sh <= 0) return null;
        int left = sw;
        int right = -1;
        int top = -1;
        int bottom = -1;
        for (int r = 0; r < sh; r++) {
            int row = (sy + r) * stride + sx;
            for (int c = 0; c < sw; c++) {
                int index = src[row + c] & 0xff;
                if (index >= palette.length || palette[index] >>> 24 == 0) continue;
                if (top < 0) top = r;
                bottom = r;
                if (c < left) left = c;
                if (c > right) right = c;
            }
        }
        if (top < 0) return null;
        int width = right - left + 1;
        int height = bottom - top + 1;
        byte[] out = new byte[width * height];
        for (int r = 0; r < height; r++) {
            System.arraycopy(src, (sy + top + r) * stride + sx + left, out, r * width, width);
        }
        return new SubtitlePicture.Part(x + left, y + top, width, height, out);
    }

    // A palette cut after its last visible entry; an index past the end is transparent.
    static int[] trim(int[] palette) {
        int last = palette.length - 1;
        while (last > 0 && palette[last] >>> 24 == 0) last--;
        return Arrays.copyOf(palette, last + 1);
    }
}
