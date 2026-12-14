package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.core.hive365.StationPalette;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

// Which page this player has open on each station screen, in this game's memory only: a press changes only their own
// view, and a screen nobody chose a page for shows Listen.
public final class HiveTvState {
    private static final int MAX = 64;
    private static final Map<BlockPos, String> PAGES = new HashMap<>();
    private static String artist = "";
    private static String title = "";
    private static String message = "";
    private static StationPalette.Tokens tokens = StationPalette.HIVE_NIGHT;
    private static long version;

    private HiveTvState() {
    }

    public static String page(BlockPos receiverPos) {
        return PAGES.getOrDefault(receiverPos, "listen");
    }

    public static void page(BlockPos receiverPos, String page) {
        if (PAGES.size() >= MAX && !PAGES.containsKey(receiverPos)) PAGES.clear();
        PAGES.put(receiverPos.immutable(), page);
    }

    // The player's unsent request and shoutout, shown only on their own view of a screen.
    public static String artist() {
        return artist;
    }

    public static String title() {
        return title;
    }

    public static String message() {
        return message;
    }

    public static void artist(String text) {
        artist = text;
        version++;
    }

    public static void title(String text) {
        title = text;
        version++;
    }

    public static void message(String text) {
        message = text;
        version++;
    }

    public static long version() {
        return version;
    }

    // The colours of the station screen last drawn, for the dialogs it opens.
    public static StationPalette.Tokens tokens() {
        return tokens;
    }

    public static void tokens(StationPalette.Tokens t) {
        if (t != null) tokens = t;
    }

    public static void clear() {
        PAGES.clear();
        artist = "";
        title = "";
        message = "";
        version++;
    }
}
