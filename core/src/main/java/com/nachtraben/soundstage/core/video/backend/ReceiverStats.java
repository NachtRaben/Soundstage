package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.NoPictureReason;

// What an operator's Stats tab shows of the one receiver it was opened on, beside the whole server's figures.
// `frameRateTenths` is the picture's own rate as its source states it, 0 when the source states none.
public record ReceiverStats(ServerVideoStats.Row picture, boolean passing, NoPictureReason noPicture,
                            int frameRateTenths, int watching, int hearing, boolean surround) {

    public static final ReceiverStats NONE = new ReceiverStats(null, false, NoPictureReason.NONE, 0, 0, 0, false);

    // A watcher or hearer count past this is a malformed packet: no server holds that many players near one receiver.
    public static final int MAX_PLAYERS = 100_000;

    public ReceiverStats {
        if (noPicture == null) noPicture = NoPictureReason.NONE;
        frameRateTenths = Math.max(0, Math.min(frameRateTenths, 10_000));
        watching = Math.max(0, Math.min(watching, MAX_PLAYERS));
        hearing = Math.max(0, Math.min(hearing, MAX_PLAYERS));
    }
}
