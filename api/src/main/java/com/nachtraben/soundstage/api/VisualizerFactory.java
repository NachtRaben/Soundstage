package com.nachtraben.soundstage.api;

/**
 * A scene offered in a display's Visualizer choice, registered with {@link Registrar#visualizer} on the client side.
 * An add-on implements it; methods added within 1.x are default methods. Its methods run on the game's threads at
 * start and on Soundstage's now-playing thread, and answer at once.
 */
public interface VisualizerFactory {
    /**
     * The scene's id: 1 to 32 of {@code a-z}, {@code 0-9} and {@code _}, unique within the add-on. A display saves
     * the choice as {@code <addon>:<id>}.
     */
    String id();

    /** The scene's name in the choice: a language key the player's game translates, or words shown as written. */
    String title();

    /** A new scene for one display; each display has its own. */
    Visualizer create();

    /**
     * For a {@link VectorVisualizer}: the shader that draws it, as {@code <namespace>:<name>}, read from
     * {@code assets/<namespace>/shaders/core/<name>.fsh}. Read once, when the add-on is registered; "" for none.
     */
    default String shader() {
        return "";
    }
}
