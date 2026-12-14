package com.nachtraben.soundstage.api.receiver;

/** What is starting a track on a receiver. Constants may be added within 1.x. */
public enum StartCause {
    /**
     * A player: a track added to an idle receiver, Play now, Play, Skip, or a station or search result picked. The
     * request's {@link StartRequest#asker()} names them.
     */
    PLAYER,
    /** The queue moving on by itself once a track ended, including Repeat. */
    NEXT,
    /** A receiver coming back with its saved track after its chunk or the server loaded. */
    RESTORE,
    /** A player sharing their own audio through the receiver. */
    SHARE,
    /** An add-on's {@link Broadcast} tuning the receiver in. */
    BROADCAST,
    /** An add-on's {@link Receiver#resume()} or {@link Receiver#skip(String)}; no player asks. */
    ADDON
}
