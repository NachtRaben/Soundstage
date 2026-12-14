package com.nachtraben.soundstage.api.receiver;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * Every receiver and party box loaded on the server, from {@code Registrar.receivers()} on the server side. Soundstage
 * implements this interface; an add-on calls it and never implements it, not even in its tests, since methods may be
 * added within 1.x. On a player's game, and on a Soundstage without this API, it is {@link #UNAVAILABLE}: empty, and
 * every control reaches nothing.
 *
 * <p>Server thread only, as {@link Receiver}, but for {@link #onServerThread(Runnable)}, which any thread may call.
 *
 * <pre>{@code
 * Receivers receivers = registrar.receivers();
 * receivers.near("minecraft:overworld", 0, 64, 0, 100).stop("The stage is closed");
 * }</pre>
 */
public interface Receivers {
    Receivers UNAVAILABLE = new Unavailable();

    /** Whether a server is running, so there are receivers to find; false for {@link #UNAVAILABLE}. */
    boolean available();

    /** Every loaded receiver, in every dimension. */
    Selection all();

    /** By dimension id, such as {@code "minecraft:the_nether"}. */
    Selection in(String dimension);

    /** Receivers in that dimension within radius blocks of the point, measured to the receiver's block centre. */
    Selection near(String dimension, double x, double y, double z, double radius);

    /** The receivers with these keys, as each is loaded; the keys are copied. */
    Selection of(Collection<ReceiverKey> keys);

    /** The loaded receiver there, or null. */
    Receiver at(ReceiverKey key);

    /** The broadcasts that have not ended. */
    List<Broadcast> broadcasts();

    /**
     * Runs the task on the server thread, at once when called there; an exception from it is logged. With no server
     * running, or once the server has begun to stop, the task may be dropped, not run, on any thread.
     */
    void onServerThread(Runnable task);

    /**
     * This add-on's own folder in the running world's save, for state that belongs to that world (in singleplayer,
     * each world has its own), or null while no server runs. Any thread. The folder is not created until the add-on
     * writes to it.
     */
    default Path worldDir() {
        return null;
    }
}
