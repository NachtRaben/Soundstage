package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;
import java.util.UUID;

/**
 * A track about to be heard on a receiver, put to every {@link StartGate} before it starts. Soundstage makes these; an
 * add-on reads them, and makes one only in its own tests. A track resuming from a pause, or played again by Soundstage
 * itself (a reconnect, a picture switched on), is not a start and is not asked about.
 */
public final class StartRequest {
    private final Receiver receiver;
    private final Track track;
    private final StartCause cause;
    private final UUID asker;

    public StartRequest(Receiver receiver, Track track, StartCause cause, UUID asker) {
        this.receiver = Objects.requireNonNull(receiver, "receiver");
        this.track = Objects.requireNonNull(track, "track");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.asker = asker;
    }

    public Receiver receiver() {
        return receiver;
    }

    public Track track() {
        return track;
    }

    public StartCause cause() {
        return cause;
    }

    /** The player whose action starts it, or null when the queue, a restore or a broadcast does. */
    public UUID asker() {
        return asker;
    }
}
