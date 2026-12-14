package com.nachtraben.soundstage.api.receiver;

/** What a receiver does when a track ends, as its Loop button sets. Constants may be added within 1.x. */
public enum Loop {
    /** Plays the next queued track, and stops at the queue's end. */
    OFF,
    /** Plays the same track again. */
    TRACK,
    /** Puts each finished track back at the end of the queue. */
    QUEUE
}
