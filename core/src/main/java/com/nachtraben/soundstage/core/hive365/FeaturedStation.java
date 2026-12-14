package com.nachtraben.soundstage.core.hive365;

import java.util.Locale;

public record FeaturedStation(String id, String name, String streamUrl, String nowPlayingUrl, String socketUrl,
                              String channel, String autoDjArt, String autoDjName, String backendUrl) {

    public boolean plays(String url) {
        return url != null && !url.isBlank() && bare(url).equals(bare(streamUrl));
    }

    // Scheme, query and a trailing slash differ between how a link is typed and how the player reports it.
    private static String bare(String url) {
        String s = url.strip().toLowerCase(Locale.ROOT);
        int query = s.indexOf('?');
        if (query >= 0) s = s.substring(0, query);
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // Default and DJ upload art carries no colour of the song, so the station's own look stays.
    public boolean isPlaceholderArt(String url) {
        return url == null || url.isBlank() || url.contains("/static/uploads/" + id + "/album_art.")
                || url.contains("/streamer/0/art");
    }
}
