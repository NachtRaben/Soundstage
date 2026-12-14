package com.nachtraben.soundstage.hive365.client;

import dev.armadeus.armalib.ui.ArtworkCache;

import java.io.IOException;

// The station's bee, as the apps draw it in their header: a picture shipped in the jar, held beside the cover art so
// a page names it the same way.
public final class HiveArt {
    public static final String BEE = "soundstage:hive365-bee";
    private static boolean failed;
    private static boolean relayed;

    private HiveArt() {
    }

    // The bee's picture name for a page, or "" when it could not be read.
    public static String bee() {
        if (failed) return "";
        // The cache is emptied when the player leaves a world; asked for the bee again, it reads it from the jar here.
        if (!relayed) {
            relayed = true;
            ArtworkCache.relay(BEE, key -> read());
        }
        return failed ? "" : "mc:art:" + BEE;
    }

    private static void read() {
        try {
            byte[] png = StationScreenPage.RESOURCES.bytes("bee.png");
            ArtworkCache.put(BEE, png);
        } catch (IOException | RuntimeException e) {
            failed = true;
            ArtworkCache.fail(BEE);
        }
    }
}
