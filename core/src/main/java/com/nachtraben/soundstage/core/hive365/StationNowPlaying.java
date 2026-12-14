package com.nachtraben.soundstage.core.hive365;

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public record StationNowPlaying(String stationId, String title, String artist, String art, boolean placeholderArt,
                                boolean live, String dj, String show, String djArt, String nextTitle,
                                String nextArtist, long durationMillis, long elapsedMillis, String songId,
                                String nextArt, List<Played> history) {

    public static final int MAX_HISTORY = 4;

    public record Played(String title, String artist, String art) {
        public Played {
            title = text(title);
            artist = text(artist);
            art = text(art);
        }
    }

    private static final String SEPARATOR = " :: ";

    public StationNowPlaying {
        stationId = text(stationId);
        title = text(title);
        artist = text(artist);
        art = text(art);
        dj = text(dj);
        show = text(show);
        djArt = text(djArt);
        nextTitle = text(nextTitle);
        nextArtist = text(nextArtist);
        songId = text(songId);
        nextArt = text(nextArt);
        history = history == null ? List.of()
                : List.copyOf(history.subList(0, Math.min(MAX_HISTORY, history.size())));
        durationMillis = Math.max(0, durationMillis);
        elapsedMillis = Math.max(0, elapsedMillis);
    }

    public boolean sameSong(StationNowPlaying other) {
        return other != null && songId.equals(other.songId) && title.equals(other.title)
                && artist.equals(other.artist) && live == other.live && dj.equals(other.dj)
                && show.equals(other.show) && nextTitle.equals(other.nextTitle)
                && history.equals(other.history);
    }

    // Everything the station look draws; the elapsed time is not drawn as sent, since the client keeps time itself.
    public boolean sameLook(StationNowPlaying other) {
        return other != null && equals(new StationNowPlaying(other.stationId, other.title, other.artist, other.art,
                other.placeholderArt, other.live, other.dj, other.show, other.djArt, other.nextTitle, other.nextArtist,
                other.durationMillis, elapsedMillis, other.songId, other.nextArt, other.history));
    }

    public static StationNowPlaying parse(FeaturedStation station, String json) throws IOException {
        return of(station, JsonBrowser.parse(json));
    }

    // The REST answer and a websocket publication's "np" share one shape.
    public static StationNowPlaying of(FeaturedStation station, JsonBrowser np) {
        if (np == null || np.isNull()) return null;
        JsonBrowser now = np.get("now_playing");
        JsonBrowser song = now.get("song");
        if (song.isNull()) return null;
        JsonBrowser liveBlock = np.get("live");
        boolean live = liveBlock.get("is_live").asBoolean(false);
        String liveArt = text(liveBlock.get("art").text());
        String songArt = text(song.get("art").text());
        String dj = "";
        String show = "";
        String djArt = station.autoDjArt();
        if (live) {
            String raw = decode(text(liveBlock.get("streamer_name").text()));
            int at = raw.indexOf(SEPARATOR);
            dj = (at >= 0 ? raw.substring(0, at) : raw).trim();
            show = at >= 0 ? raw.substring(at + SEPARATOR.length()).trim() : "";
            if (!liveArt.isEmpty()) djArt = liveArt;
        } else {
            dj = station.autoDjName();
        }
        // A live song without its own cover carries the DJ's picture; the station's look shows instead.
        boolean djAsCover = live && !liveArt.isEmpty() && liveArt.equals(songArt);
        boolean placeholder = djAsCover || station.isPlaceholderArt(songArt);
        String nextTitle = "";
        String nextArtist = "";
        String nextArt = "";
        // While a DJ is live the queued AutoDJ track is frozen, not what plays next.
        if (!live) {
            JsonBrowser next = np.get("playing_next").get("song");
            nextTitle = decode(text(next.get("title").text()));
            nextArtist = decode(text(next.get("artist").text()));
            nextArt = text(next.get("art").text());
            nextArt = station.isPlaceholderArt(nextArt) ? "" : HivePictures.cover(nextArt);
        }
        List<Played> history = new ArrayList<>();
        for (JsonBrowser entry : np.get("song_history").values()) {
            if (history.size() >= MAX_HISTORY) break;
            JsonBrowser played = entry.get("song");
            String playedTitle = decode(text(played.get("title").text()));
            if (playedTitle.isEmpty()) playedTitle = decode(text(played.get("text").text()));
            if (playedTitle.isEmpty()) continue;
            String playedArt = text(played.get("art").text());
            history.add(new Played(playedTitle, decode(text(played.get("artist").text())),
                    station.isPlaceholderArt(playedArt) ? "" : HivePictures.cover(playedArt)));
        }
        long duration = live ? 0 : Math.max(0, now.get("duration").asLong(0)) * 1000;
        long elapsed = Math.max(0, now.get("elapsed").asLong(0)) * 1000;
        if (duration > 0) elapsed = Math.min(elapsed, duration);
        String title = decode(text(song.get("title").text()));
        String artist = decode(text(song.get("artist").text()));
        if (title.isEmpty()) title = decode(text(song.get("text").text()));
        return new StationNowPlaying(station.id(), title, artist, placeholder ? "" : HivePictures.cover(songArt),
                placeholder, live, dj,
                show, djArt, nextTitle, nextArtist, duration, elapsed, text(song.get("id").text()), nextArt, history);
    }

    public String onAirName() {
        return dj;
    }

    static String decode(String s) {
        return HiveListsJson.decode(s);
    }

    private static String text(String s) {
        return s == null ? "" : s.strip();
    }
}
