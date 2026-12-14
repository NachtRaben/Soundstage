package com.nachtraben.soundstage.api;

/** Why a live share ended. Constants may be added within 1.x; treat one you do not know as {@link #STOPPED}. */
public enum LiveEnd {
    /** The add-on, the sharer or a player at the receiver stopped it. */
    STOPPED,
    /** The sharer left the server. */
    LEFT,
    /** A newer share from the same player took its place. */
    REPLACED,
    /** {@link LiveFeed#wentQuiet(long)} said the sound stopped arriving. */
    WENT_QUIET,
    /** The receiver went on to something else: a pick, Skip, a station or a broadcast. */
    RECEIVER_MOVED_ON,
    /** The receiver was paused. */
    PAUSED,
    /** The receiver was broken or unloaded. */
    RECEIVER_GONE,
    /** It could not be played. */
    FAILED,
    /** The server is stopping. */
    SERVER_STOPPING
}
