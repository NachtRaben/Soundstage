package com.nachtraben.soundstage.api.receiver;

/**
 * What a player is trying to do to a receiver, as Soundstage's own rules tell them apart. Constants may be added within
 * 1.x; an {@link ActionGate} should allow a constant it does not know.
 */
public enum Action {
    /**
     * Put a track in the queue or play one: a link, a search, a library pick, Add all, or browsing a library to do
     * so.
     */
    ADD,
    /**
     * Change what plays or how: play, pause, skip, stop, seek, volume, repeat, shuffle, the picture, levelling, the
     * audio track, the crossover, and every change to the queue (move, remove, clear, play now, undo).
     */
    CONTROL,
    /** Lock or unlock the receiver. */
    LOCK,
    /**
     * Link, unlink or change the receiver's speakers and screens: the link tool, a speaker's settings, a display's
     * fit, the receiver's casing.
     */
    LINK,
    /** Share their own audio through the receiver. */
    SHARE
}
