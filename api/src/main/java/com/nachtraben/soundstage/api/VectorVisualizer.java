package com.nachtraben.soundstage.api;

/**
 * A scene drawn at the card's own size by the add-on's shader, named by {@link VisualizerFactory#shader()}. Each step
 * sets up to {@link #PARAMS} values and may update a data picture of up to {@link #MAX_DATA_SIDE} pixels a side, which
 * the shader reads; the package documentation describes the shader. An add-on implements it; methods added within 1.x
 * are default methods. Threads and failures are as {@link Visualizer}'s.
 */
public interface VectorVisualizer extends Visualizer {
    int PARAMS = 256;
    int MAX_DATA_SIDE = 1024;

    /**
     * The data picture's width in pixels, read before each step; 0 for none. Sizes over {@link #MAX_DATA_SIDE} are
     * cut to it.
     */
    default int dataWidth() {
        return 0;
    }

    /** The data picture's height in pixels, as {@link #dataWidth()}. */
    default int dataHeight() {
        return 0;
    }

    /**
     * Sets this step's values and data through {@code out}. Values not set this step are 0. A step may send at most
     * {@link #MAX_DATA_FACTOR} times its data picture's bytes; past that, the scene is left out.
     */
    void step(VisualizerInput in, VectorTarget out);

    /** How many times its data picture's bytes one step may send through {@link VectorTarget#data}. */
    int MAX_DATA_FACTOR = 2;

    /** Not called for a vector scene. */
    @Override
    default void step(VisualizerInput in, int[] rgb) {
    }
}
