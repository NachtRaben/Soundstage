package com.nachtraben.soundstage.api;

import java.util.UUID;

/**
 * Who a library or resolver is asked for. Soundstage makes these; an add-on reads them, and makes one only in its own
 * tests.
 *
 * @param player   the player's id, or {@link #SERVER}
 * @param name     the player's name as the server shows it, or "Server"
 * @param operator whether the player is one of the server's operators; false for the server
 * @param language the player's game language, such as {@code "de_de"}; "" when unknown, and for the server
 */
public record Requester(UUID player, String name, boolean operator, String language) {
    public static final UUID SERVER = new UUID(0L, 0L);

    /**
     * Soundstage asking for itself, with no player: for an item an add-on adds to a receiver, and when it resolves a
     * queue restored after the receiver loaded, whose items were admitted under the players who added them. A resolver
     * that refuses some players decides what the server itself may have.
     */
    public static Requester server() {
        return new Requester(SERVER, "Server", false, "");
    }

    public boolean isServer() {
        return SERVER.equals(player);
    }
}
