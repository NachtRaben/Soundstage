package com.nachtraben.soundstage.core.hive365;

import java.util.Locale;

public enum StationVote {
    CHOON,
    POON,
    DJFTW;

    // As far as a screen takes a press from a player's aim; the server holds a vote packet to the same distance.
    public static final double REACH = 24;

    public boolean forSong() {
        return this != DJFTW;
    }

    public static StationVote named(String name) {
        if (name == null) return null;
        try {
            return valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
