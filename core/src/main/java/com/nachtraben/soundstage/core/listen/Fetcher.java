package com.nachtraben.soundstage.core.listen;

import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;

// Who opens a playing item's stream: the server, for one timeline, sign-ins and keys it holds; each listener's own game
// only for a live radio station on Soundstage's own built-in list, so the station counts its listeners itself.
public enum Fetcher {
    SERVER,
    LISTENERS;

    public static final int MAX_KEY = 256;
    private static final String STATION = "station:";

    public static Fetcher of(String uri, String identifier) {
        return FeaturedStations.playing(uri, identifier) != null ? LISTENERS : SERVER;
    }

    // The name the server gives listeners for a station they fetch themselves; null when the server fetches the item.
    public static String keyOf(String uri, String identifier) {
        FeaturedStation station = FeaturedStations.playing(uri, identifier);
        return station == null ? null : STATION + station.id();
    }

    // The station a key names in this game's own built-in list, or null for a key this game doesn't know.
    public static FeaturedStation stationOf(String key) {
        if (key == null || !key.startsWith(STATION)) return null;
        return FeaturedStations.byId(key.substring(STATION.length()));
    }
}
