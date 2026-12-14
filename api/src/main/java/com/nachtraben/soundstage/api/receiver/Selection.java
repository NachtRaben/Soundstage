package com.nachtraben.soundstage.api.receiver;

import java.util.List;
import java.util.function.Predicate;

/**
 * A set of receivers, chosen by a rule rather than listed once: a receiver that loads later and fits the rule is in
 * it. Made by {@link Receivers}; narrowed with {@link #where(Predicate)}. Soundstage implements this interface; an
 * add-on calls it and never implements it, not even in its tests, since methods may be added within 1.x. Server
 * thread only, as {@link Receiver}.
 *
 * <pre>{@code
 * int stopped = receivers.in("minecraft:overworld").where(r -> !r.partyBox()).stop("Closing time");
 * }</pre>
 */
public interface Selection {
    /** The loaded receivers that fit now. */
    List<Receiver> receivers();

    /** Whether the receiver with that key is loaded and fits now. */
    boolean contains(ReceiverKey key);

    /**
     * The receivers of this selection that also pass the filter; the filter is asked on the server thread, also while
     * a receiver loads. A filter that throws leaves that receiver out, and the server log names the add-on.
     */
    Selection where(Predicate<Receiver> filter);

    /** Each control returns how many receivers it reached. See {@link Receiver#stop(String)}. */
    int stop(String reason);

    /** See {@link Receiver#pause(String)}. */
    int pause(String reason);

    /** See {@link Receiver#resume()}. */
    int resume();

    /** See {@link Receiver#skip(String)}. */
    int skip(String reason);

    /** See {@link Receiver#clearQueue(String)}. */
    int clearQueue(String reason);

    /**
     * Tunes every receiver of the selection into one link, as a station takes over: it plays over each queue, the
     * queue is kept, and when the broadcast ends each receiver goes back to what it did before: the featured station
     * or share it was playing, else its queue carries on with the track it was playing, else it is left stopped. A
     * receiver that loads while it runs, and fits the selection, joins it. The start gates are asked for each receiver
     * ({@link StartCause#BROADCAST}), and going back asks them as a receiver coming back does
     * ({@link StartCause#RESTORE}). Muted players neither hear nor see any of it.
     *
     * <p>A player's pick, Stop or Skip on a receiver takes it off the broadcast, and it stays off when its chunk loads
     * again; a receiver that unloads while tuned in joins again when it loads. A newer broadcast takes over a receiver
     * from an older one. A broadcast ends by itself when its link ends or fails, and when no receiver is tuned in any
     * more; {@link Broadcast#started()} fails when no receiver could be tuned in or the link stopped before it was
     * heard.
     *
     * <p>A link the server fetches is fetched and decoded once for the whole broadcast, so every receiver plays the
     * same moment. A link with a picture shows it on every receiver's displays (party boxes have none), made once from
     * that one fetch and kept in step with each receiver's sound. An item each listener's game fetches itself (a
     * featured station) is instead tuned on every receiver. The server's
     * link rules apply as for a player's link.
     */
    Broadcast broadcast(String link);
}
