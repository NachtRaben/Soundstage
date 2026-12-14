package com.nachtraben.soundstage.core.video;

// Why a display shows what is playing instead of a picture the server could not make, as a screen shows it.
public enum NoPictureReason {
    NONE(""),
    BUSY("gui.soundstage.card.reason.busy"),
    CONVERTING("gui.soundstage.card.reason.converting"),
    UNREAD("gui.soundstage.card.reason.unread"),
    TOO_LARGE("gui.soundstage.card.reason.too_large"),
    LIMIT("gui.soundstage.card.reason.limit"),
    BANDWIDTH("gui.soundstage.card.reason.bandwidth"),
    NO_ENCODER("gui.soundstage.card.reason.no_encoder"),
    COPY_FAILED("gui.soundstage.card.reason.copy_failed");

    private final String key;

    NoPictureReason(String key) {
        this.key = key;
    }

    // The translation key of the line the card shows, empty for NONE.
    public String key() {
        return key;
    }

    // A reason read from a packet; a number outside the list is a malformed packet.
    public static NoPictureReason ofOrdinal(int ordinal) {
        NoPictureReason[] all = values();
        if (ordinal < 0 || ordinal >= all.length) {
            throw new IllegalArgumentException("no such reason for a missing picture: " + ordinal);
        }
        return all[ordinal];
    }
}
