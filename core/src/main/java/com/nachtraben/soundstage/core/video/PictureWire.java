package com.nachtraben.soundstage.core.video;

import java.io.ByteArrayOutputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

// A picture cue as a viewer is sent it: each part's box on the canvas, the palette, and every part's palette indexes
// deflated once, one part after another. A fade carries no indexes and names the cue whose indexes it reuses.
public record PictureWire(long startMs, long endMs, int canvasWidth, int canvasHeight, int[] boxes, int[] palette,
                          long pixelsFrom, byte[] deflated) {
    public static final int MAX_BYTES = 256 * 1024;
    public static final int MAX_DATA = MAX_BYTES - 4096;
    public static final int MAX_ATLAS_PIXELS = 2 * PictureLimits.MAX_OBJECT_PIXELS;
    private static final int HEADER_BYTES = 64;

    public PictureWire {
        String problem = problem(canvasWidth, canvasHeight, boxes.length / 4, palette.length, deflated.length);
        if (problem == null && boxes.length % 4 != 0) problem = "boxes";
        for (int part = 0; problem == null && part < boxes.length / 4; part++) {
            problem = boxProblem(canvasWidth, canvasHeight, boxes[part * 4], boxes[part * 4 + 1], boxes[part * 4 + 2],
                    boxes[part * 4 + 3]);
        }
        if (problem == null) problem = atlasProblem(boxes);
        if (problem == null && (pixelsFrom == SubtitlePicture.OWN_PIXELS) == (deflated.length == 0)) problem = "pixels";
        if (problem == null && endMs <= startMs) problem = "an end before its start";
        if (problem != null) throw new IllegalArgumentException(problem);
    }

    // The checks a codec makes before it allocates anything: null when the counts are within the limits.
    public static String problem(int canvasWidth, int canvasHeight, int parts, int paletteLength, int dataLength) {
        if (canvasWidth < PictureLimits.MIN_CANVAS || canvasWidth > PictureLimits.MAX_CANVAS_WIDTH
                || canvasHeight < PictureLimits.MIN_CANVAS || canvasHeight > PictureLimits.MAX_CANVAS_HEIGHT) {
            return "a canvas of " + canvasWidth + "x" + canvasHeight;
        }
        if (parts < 1 || parts > SubtitlePicture.MAX_PARTS) return parts + " parts";
        if (paletteLength < 1 || paletteLength > SubtitlePicture.MAX_PALETTE) return paletteLength + " colours";
        if (dataLength < 0 || dataLength > MAX_DATA) return dataLength + " bytes of pixels";
        return null;
    }

    public static String boxProblem(int canvasWidth, int canvasHeight, int x, int y, int width, int height) {
        if (x < 0 || y < 0 || width < 1 || height < 1 || width > canvasWidth - x || height > canvasHeight - y) {
            return "a part outside its canvas";
        }
        if ((long) width * height > PictureLimits.MAX_OBJECT_PIXELS) return "a part of " + width + "x" + height;
        return null;
    }

    public static String atlasProblem(int[] boxes) {
        long width = 0, height = 0;
        for (int part = 0; part < boxes.length / 4; part++) {
            width = Math.max(width, boxes[part * 4 + 2]);
            height += boxes[part * 4 + 3];
        }
        return width * height > MAX_ATLAS_PIXELS ? "parts too large to show together" : null;
    }

    // Null when the cue holds no picture, or its indexes would not fit one cue's bytes even deflated.
    public static PictureWire of(SubtitleCue cue) {
        SubtitlePicture picture = cue.picture();
        if (picture == null) return null;
        int[] boxes = new int[picture.parts().size() * 4];
        for (int part = 0; part < picture.parts().size(); part++) {
            SubtitlePicture.Part box = picture.parts().get(part);
            boxes[part * 4] = box.x();
            boxes[part * 4 + 1] = box.y();
            boxes[part * 4 + 2] = box.width();
            boxes[part * 4 + 3] = box.height();
        }
        byte[] deflated = picture.paletteOnly() ? new byte[0] : deflate(picture);
        if (deflated == null) return null;
        try {
            return new PictureWire(cue.startMs(), cue.endMs(), picture.canvasWidth(), picture.canvasHeight(), boxes,
                    picture.palette(), picture.pixelsFrom(), deflated);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] deflate(SubtitlePicture picture) {
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            for (SubtitlePicture.Part part : picture.parts()) {
                if (part.pixels() == null) return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] chunk = new byte[8192];
            int parts = picture.parts().size();
            for (int part = 0; part < parts; part++) {
                deflater.setInput(picture.parts().get(part).pixels());
                if (part == parts - 1) deflater.finish();
                while (part == parts - 1 ? !deflater.finished() : !deflater.needsInput()) {
                    int made = deflater.deflate(chunk, 0, chunk.length, Deflater.NO_FLUSH);
                    out.write(chunk, 0, made);
                    if (out.size() > MAX_DATA) return null;
                }
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    public boolean paletteOnly() {
        return pixelsFrom != SubtitlePicture.OWN_PIXELS;
    }

    public int parts() {
        return boxes.length / 4;
    }

    public int x(int part) {
        return boxes[part * 4];
    }

    public int y(int part) {
        return boxes[part * 4 + 1];
    }

    public int width(int part) {
        return boxes[part * 4 + 2];
    }

    public int height(int part) {
        return boxes[part * 4 + 3];
    }

    // The parts stacked in one picture: as wide as the widest, as tall as all of them.
    public int atlasWidth() {
        int width = 0;
        for (int part = 0; part < parts(); part++) width = Math.max(width, width(part));
        return width;
    }

    public int atlasHeight() {
        int height = 0;
        for (int part = 0; part < parts(); part++) height += height(part);
        return height;
    }

    public int indexBytes() {
        int bytes = 0;
        for (int part = 0; part < parts(); part++) bytes += width(part) * height(part);
        return bytes;
    }

    // What the cue costs to send and to hold as sent.
    public int bytes() {
        return HEADER_BYTES + 4 * boxes.length + 4 * palette.length + deflated.length;
    }

    // Exactly indexBytes() palette indexes, or null when the data inflates to any other length.
    public byte[] inflate() {
        if (paletteOnly()) return null;
        byte[] indexes = new byte[indexBytes()];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(deflated);
            int filled = 0;
            while (filled < indexes.length) {
                int made = inflater.inflate(indexes, filled, indexes.length - filled);
                if (made == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) {
                    return null;
                }
                filled += made;
            }
            if (!inflater.finished() && inflater.inflate(new byte[1]) > 0) return null;
            return inflater.finished() ? indexes : null;
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
    }
}
