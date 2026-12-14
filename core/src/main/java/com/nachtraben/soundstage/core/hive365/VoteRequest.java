package com.nachtraben.soundstage.core.hive365;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

// One vote as it goes to a station: the address from the built-in station only, and a body of the name and source.
public record VoteRequest(URI uri, String body, Map<String, String> headers) {
    public static final String SOURCE = "soundstage";
    public static final int MAX_NAME = 32;
    public static final int MAX_SERVER_NAME = 32;
    // The station stores a voter's name in a column of this many characters.
    public static final int MAX_KEYED_NAME = 255;

    public static VoteRequest plain(FeaturedStation station, StationVote vote, String name) {
        String n = name(name);
        String base = backend(station);
        if (base == null || vote == null || n.isEmpty()) return null;
        return new VoteRequest(URI.create(base + path(vote)), body(n, vote),
                Map.of("Content-Type", "application/json"));
    }

    // A server's own vote for one of its players, under the station's key; the name must be the one in the body.
    public static VoteRequest keyed(FeaturedStation station, StationVote vote, String userName, String key) {
        String n = ascii(userName, MAX_KEYED_NAME);
        String k = ascii(key, 256);
        String base = backend(station);
        if (base == null || vote == null || n.isEmpty() || k.isEmpty()) return null;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-API-KEY", k);
        headers.put("X-USER-NAME", n);
        return new VoteRequest(URI.create(base + "/key-secure" + path(vote)), body(n, vote), Map.copyOf(headers));
    }

    public static String attributed(String account, String serverName) {
        return ascii(ascii(account, MAX_NAME) + " (" + serverName(serverName) + ")", MAX_KEYED_NAME);
    }

    // Any name the player likes, as the station's app allows, without control characters and clipped.
    public static String name(String raw) {
        return TextRequest.clean(raw, MAX_NAME);
    }

    public static String serverName(String raw) {
        return ascii(raw, MAX_SERVER_NAME);
    }

    // Header values travel as single bytes, so a keyed name keeps to printable ASCII.
    static String ascii(String raw, int max) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (char c : raw.strip().toCharArray()) {
            if (c >= 0x20 && c < 0x7f && out.length() < max) out.append(c);
        }
        return out.toString().strip();
    }

    // Only the station's own HTTPS address, with nothing before its host.
    static String backend(FeaturedStation station) {
        if (station == null || station.backendUrl() == null) return null;
        String url = station.backendUrl().strip();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (!url.startsWith("https://")) return null;
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                return null;
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
        return url;
    }

    private static String path(StationVote vote) {
        return vote.forSong() ? "/rating/song" : "/rating/streamer";
    }

    static String body(String name, StationVote vote) {
        StringBuilder b = new StringBuilder("{\"name\":\"");
        for (char c : name.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\');
            b.append(c);
        }
        b.append("\",\"source\":\"").append(SOURCE).append('"');
        if (vote.forSong()) b.append(",\"type\":\"").append(vote.name()).append('"');
        return b.append('}').toString();
    }
}
