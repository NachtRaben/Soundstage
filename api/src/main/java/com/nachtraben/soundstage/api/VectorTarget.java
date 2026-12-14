package com.nachtraben.soundstage.api;

/**
 * Where a {@link VectorVisualizer}'s step puts its values and data. Soundstage implements this interface; an add-on
 * calls it and never implements it, not even in its tests, since methods may be added within 1.x. Use it only during
 * the step it was handed to.
 */
public interface VectorTarget {
    /** The card's width in pixels. */
    int width();

    /** The card's height in pixels. */
    int height();

    /**
     * Sets one of the {@link VectorVisualizer#PARAMS} values the shader reads, from 0 to 65535; others are clamped. An
     * index outside them is ignored.
     */
    void param(int index, int value);

    /**
     * Sets a colour as two values: red and green in {@code index}, blue and alpha in {@code index + 1}, each pair as
     * high and low byte.
     *
     * @param argb the colour as {@code 0xAARRGGBB}
     */
    default void colour(int index, int argb) {
        param(index, ((argb >> 16) & 0xFF) << 8 | ((argb >> 8) & 0xFF));
        param(index + 1, (argb & 0xFF) << 8 | (argb >>> 24));
    }

    /**
     * Updates a rectangle of the data picture. A rectangle outside the picture, or bytes of the wrong length, is
     * ignored. The bytes are copied before this returns.
     *
     * @param x      the left edge, in pixels from the left
     * @param y      the top edge, in pixels from the top
     * @param width  the rectangle's width in pixels
     * @param height the rectangle's height in pixels
     * @param rgba   width times height pixels, row by row, four bytes each: red, green, blue, alpha
     */
    void data(int x, int y, int width, int height, byte[] rgba);
}
