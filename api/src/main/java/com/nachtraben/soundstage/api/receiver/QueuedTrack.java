package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;

/**
 * One entry of a receiver's queue. Its {@link #id()} names the entry for {@link Receiver#remove(long, String)} while it
 * stays in that queue; ids are never reused while the server runs. Soundstage makes these; an add-on reads them, and
 * makes one only in its own tests.
 */
public final class QueuedTrack {
    private final long id;
    private final Track track;

    public QueuedTrack(long id, Track track) {
        this.id = id;
        this.track = Objects.requireNonNull(track, "track");
    }

    public long id() {
        return id;
    }

    public Track track() {
        return track;
    }

    /** Equal when the id and the track are equal. */
    @Override
    public boolean equals(Object o) {
        return o instanceof QueuedTrack q && id == q.id && track.equals(q.track);
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id) * 31 + track.hashCode();
    }

    @Override
    public String toString() {
        return "QueuedTrack[" + id + " " + track + "]";
    }
}
