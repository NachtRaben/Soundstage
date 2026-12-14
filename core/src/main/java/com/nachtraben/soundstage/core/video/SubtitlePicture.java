package com.nachtraben.soundstage.core.video;

import java.util.List;
import java.util.zip.CRC32C;

// A picture subtitle as the server keeps it: one or two objects of 8-bit palette indexes on the film's subtitle canvas.
// A palette-only change (a fade) carries no pixels and reuses those of the cue that starts at pixelsFrom.
public record SubtitlePicture(int canvasWidth, int canvasHeight, List<Part> parts, int[] palette, long pixelsFrom,
                              long digest) {

    public static final int MAX_PARTS = 2;
    public static final int MAX_PALETTE = 256;
    public static final long OWN_PIXELS = -1;

    // One object cropped to its painted box; pixels holds width times height palette indexes, or null when reused.
    public record Part(int x, int y, int width, int height, byte[] pixels) {
        public Part {
            if (width < 1 || height < 1) throw new IllegalArgumentException("empty part");
            if (pixels != null && pixels.length != width * height) throw new IllegalArgumentException("pixels");
        }
    }

    public SubtitlePicture {
        if (canvasWidth < 1 || canvasHeight < 1) throw new IllegalArgumentException("canvas");
        if (parts.isEmpty() || parts.size() > MAX_PARTS) throw new IllegalArgumentException("parts");
        if (palette.length < 1 || palette.length > MAX_PALETTE) throw new IllegalArgumentException("palette");
        parts = List.copyOf(parts);
        for (Part part : parts) {
            if (part.x < 0 || part.y < 0 || part.x + part.width > canvasWidth || part.y + part.height > canvasHeight) {
                throw new IllegalArgumentException("part outside the canvas");
            }
            if ((part.pixels == null) != (pixelsFrom != OWN_PIXELS)) throw new IllegalArgumentException("pixels");
        }
    }

    public static SubtitlePicture of(int canvasWidth, int canvasHeight, List<Part> parts, int[] palette,
                                     long pixelsFrom) {
        CRC32C crc = new CRC32C();
        long geometry = ((long) canvasWidth << 16 | canvasHeight) * 31 + pixelsFrom;
        for (Part part : parts) {
            geometry = geometry * 31
                    + ((long) part.x << 48 | (long) part.y << 32 | (long) part.width << 16 | part.height);
            if (part.pixels != null) crc.update(part.pixels);
        }
        for (int argb : palette) {
            crc.update(argb >>> 24);
            crc.update(argb >>> 16);
            crc.update(argb >>> 8);
            crc.update(argb);
        }
        return new SubtitlePicture(canvasWidth, canvasHeight, parts, palette, pixelsFrom,
                geometry << 32 ^ crc.getValue());
    }

    public boolean paletteOnly() {
        return pixelsFrom != OWN_PIXELS;
    }

    // What the server holds for it, arrays and headers included.
    public long bytes() {
        long bytes = 64 + 16L + 4L * palette.length;
        for (Part part : parts) bytes += 48 + (part.pixels == null ? 0 : 16L + part.pixels.length);
        return bytes;
    }
}
