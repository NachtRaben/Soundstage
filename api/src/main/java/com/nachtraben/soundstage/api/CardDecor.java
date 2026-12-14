package com.nachtraben.soundstage.api;

/**
 * One piece Soundstage draws over a visualizer's scene, from {@link Visualizer#decor}. Positions and sizes are in the
 * card's pixels, from its top left corner; colours are packed {@code 0xAARRGGBB}. Make one with {@link #label},
 * {@link #tick} or {@link #artwork}.
 *
 * @param kind   what it is
 * @param text   a label's text, at most {@link #MAX_TEXT} characters; longer is cut; "" for the other kinds
 * @param x      a label's or tick's left edge, or the artwork's centre
 * @param y      a label's baseline, a tick's top, or the artwork's centre
 * @param size   a label's text height, or a tick's width; 0 for the artwork
 * @param argb   a label's or tick's colour; 0 for the artwork
 * @param radius the artwork's radius, at most the card's height; 0 for the other kinds
 */
public record CardDecor(Kind kind, String text, float x, float y, float size, int argb, float radius) {

    /** What a piece is. Constants may be added within 1.x. */
    public enum Kind {
        /** A line of text in the card's own font. */
        LABEL,
        /** A line one pixel high. */
        TICK,
        /** The track's artwork, cut to a circle. */
        ARTWORK
    }

    public static final int MAX_TEXT = 40;
    public static final int MAX_PIECES = 64;

    /** A line of text whose baseline starts at (x, y), {@code size} pixels high. */
    public static CardDecor label(String text, float x, float y, float size, int argb) {
        return new CardDecor(Kind.LABEL, text, x, y, size, argb, 0);
    }

    /** A line one pixel high and {@code width} pixels long, from (x, y) to the right. */
    public static CardDecor tick(float x, float y, float width, int argb) {
        return new CardDecor(Kind.TICK, "", x, y, width, argb, 0);
    }

    /** The track's artwork as a circle around (cx, cy); a placeholder when the track has none. */
    public static CardDecor artwork(float cx, float cy, float radius) {
        return new CardDecor(Kind.ARTWORK, "", cx, cy, 0, 0, radius);
    }
}
