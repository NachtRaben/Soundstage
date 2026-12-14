package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.api.Entry;
import com.nachtraben.soundstage.api.Kind;
import com.nachtraben.soundstage.api.Page;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The built-in stations, offered as a library beside the media folder and any add-on's.
public final class StationsLibrary {
    public static final String KEY = "soundstage:stations";
    public static final String TITLE = "Stations";

    private StationsLibrary() {}

    public static Page page(String query) {
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        List<Entry> entries = new ArrayList<>();
        for (FeaturedStation station : FeaturedStations.all()) {
            if (!q.isEmpty() && !station.name().toLowerCase(Locale.ROOT).contains(q)) continue;
            entries.add(Entry.builder(station.id(), Kind.PLAYABLE, station.name())
                    .subtitle(line(StationFeeds.last(station))).artwork(station.autoDjArt()).live(true).build());
        }
        return new Page(entries, entries.size(), TITLE);
    }

    private static String line(StationNowPlaying now) {
        if (now == null) return "";
        if (now.live() && !now.dj().isEmpty()) {
            return now.show().isEmpty() ? now.dj() : now.dj() + " · " + now.show();
        }
        if (now.artist().isEmpty()) return now.title();
        return now.artist() + " – " + now.title();
    }

    // A station plays over a receiver's queue as an app does and never joins it, however it is named: its Library row,
    // its stream's address or a pasted link to it.
    public static boolean takesOver(String identifier) {
        String stream = streamFor(identifier);
        String named = stream != null ? stream : identifier;
        return named != null && FeaturedStations.playing(named, named) != null;
    }

    // A row's identifier as the page sends it ("soundstage:stations:hive365") becomes the station's stream.
    public static String streamFor(String identifier) {
        if (identifier == null || !identifier.startsWith(KEY + ":")) return null;
        FeaturedStation station = FeaturedStations.byId(identifier.substring(KEY.length() + 1));
        return station == null ? null : station.streamUrl();
    }
}
