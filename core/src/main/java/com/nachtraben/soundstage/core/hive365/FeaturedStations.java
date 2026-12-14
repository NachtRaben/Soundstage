package com.nachtraben.soundstage.core.hive365;

import java.util.List;

public final class FeaturedStations {
    public static final FeaturedStation HIVE365 = new FeaturedStation("hive365", "Hive365",
            "https://stream.hive365.radio/listen/hive365/radio.mp3",
            "https://stream.hive365.radio/api/nowplaying/hive365",
            "wss://stream.hive365.radio/api/live/nowplaying/websocket",
            "station:hive365",
            "https://stream.hive365.radio/api/station/hive365/streamer/0/art",
            "The Beekeeper",
            "https://backend.hive365.radio");

    private static final List<FeaturedStation> ALL = List.of(HIVE365);

    public static final int MAX_ID = 32;

    private FeaturedStations() {}

    public static List<FeaturedStation> all() {
        return ALL;
    }

    public static FeaturedStation byId(String id) {
        for (FeaturedStation s : ALL) if (s.id().equals(id)) return s;
        return null;
    }

    public static FeaturedStation playing(String uri, String identifier) {
        for (FeaturedStation s : ALL) if (s.plays(uri) || s.plays(identifier)) return s;
        return null;
    }
}
