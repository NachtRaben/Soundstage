package com.nachtraben.soundstage.api;

import com.nachtraben.soundstage.api.receiver.ReceiverKey;

import java.util.Objects;
import java.util.UUID;

/**
 * Plays a player's own sound through a receiver, from {@link Registrar#liveAudio()} on the server side. Soundstage
 * implements this interface; an add-on calls it and never implements it, not even in its tests, since methods may be
 * added within 1.x. On a player's game, and on a Soundstage without this API, it is {@link #UNAVAILABLE}.
 */
public interface LiveAudio {
    /** Refuses every start as {@link LiveStart.Outcome#UNAVAILABLE}. */
    LiveAudio UNAVAILABLE = (player, receiver, title, feed) -> {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(receiver, "receiver");
        Objects.requireNonNull(feed, "feed");
        return LiveStart.refused(LiveStart.Outcome.UNAVAILABLE);
    };

    /**
     * Starts a share from the player on the receiver, which must be in the dimension the player is in and within
     * their reach. The share plays over the receiver's queue, as a featured station does, until it ends; the receiver's
     * lock, the server's permission nodes and the add-ons' action gates are asked as {@code Action.SHARE}.
     *
     * <p>Server thread only: from any other thread it throws {@link IllegalStateException}. A refusal Soundstage
     * has already explained to the player ({@link LiveStart.Outcome#LOCKED}, and {@link LiveStart.Outcome#BUSY} for a
     * full server) needs no second message. {@link LiveFeed#ended} is called once, on the server thread, and never
     * before this call has returned.
     *
     * @param player   the player who shares; never null
     * @param receiver the receiver to play through; never null. A carried speaker's key is
     *                 {@link LiveStart.Outcome#NO_RECEIVER}
     * @param title    the track's title in the queue and on the now-playing card, shown as written to every player;
     *                 null or blank for Soundstage's own
     * @param feed     the sound; never null
     */
    LiveStart start(UUID player, ReceiverKey receiver, String title, LiveFeed feed);
}
