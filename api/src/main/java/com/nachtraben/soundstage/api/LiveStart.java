package com.nachtraben.soundstage.api;

/**
 * What {@link LiveAudio#start} did. Soundstage makes these; an add-on reads them, and makes one only in its own tests.
 *
 * @param outcome whether it started, or why not
 * @param share   the share when it started, else null
 */
public record LiveStart(Outcome outcome, LiveShare share) {
    /**
     * Why a share started or not. Constants may be added within 1.x; treat one you do not know as a refusal Soundstage
     * has already explained to the player.
     */
    public enum Outcome {
        STARTED,
        /** This server cannot play shared sound, or the player is not online. */
        UNAVAILABLE,
        /** The player is too far from the receiver, or in another dimension. */
        OUT_OF_RANGE,
        /** No receiver stands there, or the key names a carried speaker, which takes no shares. */
        NO_RECEIVER,
        /**
         * The receiver's lock, a permission node or an add-on's action gate refused; the player has been told why.
         */
        LOCKED,
        /**
         * The player started shares too often in a short time, or the server's limit on receivers playing at once is
         * reached; for the limit, the player has been told.
         */
        BUSY
    }

    public static LiveStart refused(Outcome outcome) {
        return new LiveStart(outcome, null);
    }

    public boolean started() {
        return outcome == Outcome.STARTED && share != null;
    }
}
