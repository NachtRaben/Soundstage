package com.nachtraben.soundstage.api.receiver;

/** Why a track stopped playing on a receiver. Constants may be added within 1.x. */
public enum EndReason {
    /** It played to its end, or a live share or broadcast it carried ended. */
    FINISHED,
    /** A player, an add-on or the queue's own rules skipped to the next track. */
    SKIPPED,
    /** The receiver was stopped. */
    STOPPED,
    /** Another track took its place: Play now, a pick from a library, a station, a share or a broadcast. */
    REPLACED,
    /** It could not be played. */
    FAILED,
    /** The receiver was unloaded or removed while it played. */
    UNLOADED
}
