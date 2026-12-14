package com.nachtraben.soundstage.api.receiver;

import java.util.UUID;

/**
 * Hears every receiver on the server: one listener, registered with {@code Registrar.receiverListener}, follows them
 * all as they load, play and go. An add-on implements only the methods it needs; methods added within 1.x are default
 * methods that do nothing.
 *
 * <p>Calls come on the server thread, at the end of the tick in which the change happened, in the order the changes
 * happened, for one receiver and across them. A listener may call any {@link Receiver} method, including controls; the
 * events those cause come after the current one. An exception is caught and logged and never stops playback.
 *
 * <p>For one track the order is {@code started}, any number of {@code paused} and {@code resumed} pairs, then one
 * {@code ended}; the next track's {@code started} comes after it. A track that was never heard (restored paused, then
 * replaced) has no events. A track carried over internally (a stream reconnecting, the picture turned on or off)
 * stays the same track.
 *
 * <pre>{@code
 * registrar.receiverListener(new ReceiverListener() {
 *     public void started(Receiver receiver, Track track, StartCause cause) {
 *         log.info("{} plays {} (added by {})", receiver.key(), track.title(), track.addedBy());
 *     }
 * });
 * }</pre>
 */
public interface ReceiverListener {
    /**
     * A server started, before any receiver's {@link #loaded}: the time to read the world's own files
     * ({@code Receivers.worldDir()}) and start work an add-on needs only while a server runs. On a player's game it
     * comes each time they open or host a world.
     */
    default void serverStarted() {
    }

    /**
     * The server is stopping, after every share has ended and every receiver's {@link #unloaded}: the last call while
     * it runs, and the time to save and stop that work. No receiver is loaded any more.
     */
    default void serverStopping() {
    }

    /** Its chunk loaded, or it was placed; comes after {@link #placed}. */
    default void loaded(Receiver receiver) {
    }

    /** Its chunk unloaded, or it was removed; comes after {@link #removed}. */
    default void unloaded(Receiver receiver) {
    }

    /** Placed by a player (placedBy), or by something else (null). */
    default void placed(Receiver receiver, UUID placedBy) {
    }

    /** Broken or replaced; its {@link #unloaded} follows. */
    default void removed(Receiver receiver) {
    }

    /** A track joined the queue without starting; {@code entry.track().addedBy()} says who added it. */
    default void queued(Receiver receiver, QueuedTrack entry) {
    }

    /** A track began to be heard; the cause says who or what started it. */
    default void started(Receiver receiver, Track track, StartCause cause) {
    }

    /** The playing track was held at its place. */
    default void paused(Receiver receiver, Track track) {
    }

    /** A paused track plays again. */
    default void resumed(Receiver receiver, Track track) {
    }

    /** A started track will not be heard again here; the reason says why. */
    default void ended(Receiver receiver, Track track, EndReason reason) {
    }
}
