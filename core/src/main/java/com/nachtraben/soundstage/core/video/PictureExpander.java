package com.nachtraben.soundstage.core.video;

import java.nio.ByteBuffer;

// Palette indexes to straight RGBA in the wire's atlas: the parts stacked top to bottom, each from the left edge. The
// output is exactly atlas width times height; an index past the palette's end is transparent.
public final class PictureExpander {
    private PictureExpander() {}

    public static int rgbaBytes(PictureWire wire) {
        return wire.atlasWidth() * wire.atlasHeight() * 4;
    }

    // Writes rgbaBytes(wire) bytes at out's position; false, with nothing written, when indexes is not the wire's size.
    public static boolean expand(PictureWire wire, byte[] indexes, int[] palette, ByteBuffer out) {
        int atlasWidth = wire.atlasWidth();
        if (indexes == null || indexes.length != wire.indexBytes() || out.remaining() < rgbaBytes(wire)) return false;
        int start = out.position();
        int read = 0;
        int row = 0;
        for (int part = 0; part < wire.parts(); part++) {
            int width = wire.width(part), height = wire.height(part);
            for (int y = 0; y < height; y++, row++) {
                int at = start + row * atlasWidth * 4;
                for (int x = 0; x < width; x++) {
                    int index = indexes[read++] & 0xFF;
                    int argb = index < palette.length ? palette[index] : 0;
                    out.put(at++, (byte) (argb >>> 16));
                    out.put(at++, (byte) (argb >>> 8));
                    out.put(at++, (byte) argb);
                    out.put(at++, (byte) (argb >>> 24));
                }
                for (int x = width; x < atlasWidth; x++) {
                    out.putInt(at, 0);
                    at += 4;
                }
            }
        }
        out.position(start + rgbaBytes(wire));
        return true;
    }
}
