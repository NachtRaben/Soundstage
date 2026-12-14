package com.nachtraben.soundstage.core.video;

// A limit on what a picture sends each player, in kilobits a second (0 sets none). A source with several versions sends
// a smaller one; a file with one is converted, but a server's processor never converts a picture over 1080 lines.
public final class BandwidthRule {

    public static final int NO_LIMIT = 0;

    // The smallest picture a player's limit asks for, so that limit never refuses a picture outright.
    public static final int FLOOR_HEIGHT = 144;

    public static final int NOTHING_FITS = 0;

    private static final int TALLEST_STEP = 2160;

    private BandwidthRule() {}

    // The tallest picture whose copy fits the limit, or no bound at all without one.
    public static int heightFor(int limitKbps) {
        if (limitKbps <= NO_LIMIT) return Integer.MAX_VALUE;
        int fits = FLOOR_HEIGHT;
        for (int height = FLOOR_HEIGHT; height <= TALLEST_STEP; height += 2) {
            if (PictureSize.bitrateKbps(height) > limitKbps) return fits;
            fits = height;
        }
        return Integer.MAX_VALUE;
    }

    // As heightFor, for the server's own cap, which shows a notice rather than send more than it allows.
    public static int capHeight(long limitKbps) {
        if (limitKbps <= NO_LIMIT) return Integer.MAX_VALUE;
        if (PictureSize.bitrateKbps(FLOOR_HEIGHT) > limitKbps) return NOTHING_FITS;
        return heightFor((int) Math.min(Integer.MAX_VALUE, limitKbps));
    }

    // The most a version of a source that offers several, or a copy, may be, given what the displays and the cap want.
    public static int versionHeight(int wantedHeight, int limitKbps) {
        return Math.min(wantedHeight, heightFor(limitKbps));
    }

    // What one viewer may be sent, in kilobits a second: the tighter of a player's limit and the viewer's share of what
    // the server's cap leaves (`availableKbps` below 0 when no cap is set). 0 means no limit.
    public static long perViewerKbps(int playerKbps, long availableKbps, int viewers) {
        long share = availableKbps < 0 ? NO_LIMIT : Math.max(1, availableKbps / Math.max(1, viewers));
        if (playerKbps <= NO_LIMIT) return share;
        return share <= NO_LIMIT ? playerKbps : Math.min(playerKbps, share);
    }
}
