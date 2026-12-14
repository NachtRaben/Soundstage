package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;
import java.util.UUID;

/**
 * A player's action on a receiver, put to every {@link ActionGate} once Soundstage's own rules (reach and the
 * receiver's lock) and the server's permission nodes have allowed it. Soundstage makes these; an add-on reads them,
 * and makes one only in its own tests.
 */
public final class ActionRequest {
    private final UUID player;
    private final Action action;
    private final ReceiverKey key;
    private final Receiver receiver;

    public ActionRequest(UUID player, Action action, ReceiverKey key, Receiver receiver) {
        this.player = Objects.requireNonNull(player, "player");
        this.action = Objects.requireNonNull(action, "action");
        this.key = Objects.requireNonNull(key, "key");
        this.receiver = receiver;
    }

    public UUID player() {
        return player;
    }

    public Action action() {
        return action;
    }

    public ReceiverKey key() {
        return key;
    }

    /**
     * The receiver, or null when it is not loaded: a speaker or screen linked to it is being changed while the
     * receiver's chunk is not.
     */
    public Receiver receiver() {
        return receiver;
    }
}
