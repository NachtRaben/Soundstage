package com.nachtraben.soundstage.api.receiver;

import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * A link played on many receivers at once, made by {@link Selection#broadcast(String)}. Soundstage implements this
 * interface; an add-on calls it and never implements it, not even in its tests, since methods may be added within
 * 1.x. Server thread only, as {@link Receiver}.
 *
 * <pre>{@code
 * receivers.all().broadcast(link).started().whenComplete((broadcast, failed) ->
 *         context.reply(failed == null ? "On air" : "Could not start: " + failed.getMessage()));
 * }</pre>
 */
public interface Broadcast {
    /** Where a broadcast is. Constants may be added within 1.x; treat one you do not know as {@link #ON}. */
    enum State {
        /** The link is being fetched. */
        STARTING,
        /** Receivers are tuned in and playing it. */
        ON,
        /** It ended, and no receiver plays it any more. */
        ENDED
    }

    /** The link the receivers are tuned into, as it was given. */
    String link();

    /** Where it stands now. */
    State state();

    /**
     * Completes on the server thread once the broadcast's sound has reached its receivers (for an item each listener
     * fetches, once the receivers are tuned in), or exceptionally, with a message a player can read, when the link
     * cannot be played or is refused, no receiver could be tuned in, or it ended first. Soundstage's own never
     * completes before the call that made it returns; where receivers are not available it has already failed.
     */
    CompletionStage<Broadcast> started();

    /** The loaded receivers tuned in now. */
    List<Receiver> receivers();

    /**
     * Ends it everywhere; each receiver goes back to what it did before ({@link Selection#broadcast(String)}). Ending
     * an ended broadcast does nothing.
     */
    void end();
}
