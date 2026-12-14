package com.nachtraben.soundstage.api.receiver;

import java.util.UUID;

/**
 * Leaves players out of a receiver's hearers and viewers: a muted player gets none of its sound (and, for a station
 * their own game fetches, their game disconnects from it) and none of the pictures, captions or now-playing card on
 * its displays, while everyone else hears and sees it. The mutes are the add-on's own state; this is how Soundstage
 * asks for them, inside its one rule for who hears a receiver, which also chooses who is sent its pictures.
 * Registered with {@code Registrar.listenerMute}; a player muted by any add-on is muted.
 *
 * <p>Called on Soundstage's sound and picture threads, up to 50 times a second for each player in reach of each
 * playing receiver: answer from memory at once (a concurrent set lookup), never block. An exception counts as not
 * muted and is logged.
 *
 * <pre>{@code
 * Set<UUID> streamSafe = ConcurrentHashMap.newKeySet();
 * registrar.listenerMute((receiver, player) -> streamSafe.contains(player));
 * }</pre>
 */
@FunctionalInterface
public interface ListenerMute {
    boolean muted(ReceiverKey receiver, UUID player);
}
