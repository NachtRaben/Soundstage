package com.nachtraben.soundstage.api.receiver;

/** Where {@link Receiver#add} puts what it fetched. Constants may be added within 1.x. */
public enum Placement {
    /** At the end of the queue, as a player's link is added; it plays at once when nothing plays. */
    END,
    /** First in the queue, to play after the current track. */
    NEXT,
    /** In place of the current track, which goes back to the head of the queue at its place. */
    NOW
}
