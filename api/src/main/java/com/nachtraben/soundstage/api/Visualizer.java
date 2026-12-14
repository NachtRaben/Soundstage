package com.nachtraben.soundstage.api;

import java.util.List;

/**
 * One display's running scene, made by {@link VisualizerFactory#create()}. An add-on implements it; methods added
 * within 1.x are default methods. A scene is a picture of {@link #WIDTH} by {@link #HEIGHT} pixels that Soundstage
 * scales to the card, or a {@link VectorVisualizer} drawn by its own shader at the card's size.
 *
 * <p>Every method runs on Soundstage's now-playing thread, which every display on the player's game shares: answer at
 * once, and never block. {@link #step} is called at most once a drawn frame. An exception, or a {@link LinkageError},
 * leaves the scene out for the rest of the session, and the log names it once.
 */
public interface Visualizer {
    int WIDTH = 192;
    int HEIGHT = 108;

    /**
     * Draws the next picture.
     *
     * @param in  what the display hears now
     * @param rgb {@link #WIDTH} times {@link #HEIGHT} pixels, row by row from the top left, as {@code 0xRRGGBB}; it
     *            holds the last picture drawn
     */
    void step(VisualizerInput in, int[] rgb);

    /**
     * How many heights {@link VisualizerInput#spectrum()} holds for this scene, from 0, the default, for none, to
     * {@link VisualizerInput#MAX_SPECTRUM}; more are cut to it. Read before each step. A scene that needs finer pitch
     * than {@link VisualizerInput#BANDS} asks here, and Soundstage measures them from the sound it already analyses.
     */
    default int spectrumBands() {
        return 0;
    }

    /** How strongly bright pixels glow, from 0 (none) to 1. Read after each step. */
    default float bloom() {
        return 0.35f;
    }

    /**
     * Labels, ticks and a place for the artwork that Soundstage draws over the scene in the card's own font, at most
     * {@link CardDecor#MAX_PIECES}. Asked again when the card's size changes; null or empty for none.
     *
     * @param cardWidth  the card's width in pixels
     * @param cardHeight the card's height in pixels
     */
    default List<CardDecor> decor(int cardWidth, int cardHeight) {
        return List.of();
    }
}
