package com.nachtraben.soundstage.core;

import java.util.Objects;

// A service the operator runs that reads YouTube's player script in this server's place (youtube-source's remote
// cipher). The operator chose its address, so the YouTube source reaches its host even on their own network.
public record YoutubeCipherService(String address, String host, String password) {

    // How the service names this server's requests among its callers.
    public static final String USER_AGENT = "Soundstage";

    // The service the settings name, or null for none.
    public static YoutubeCipherService of(AudioSourceSettings settings) {
        Link link = link(settings.youtubeCipherAddress());
        if (link == null) return null;
        return new YoutubeCipherService(link.judged(), link.host(),
                Objects.requireNonNullElse(settings.youtubeCipherPassword(), ""));
    }

    // Empty text turns the service off; anything else must be an http or https address of its own.
    public static boolean acceptable(String text) {
        return isOff(text) || link(text) != null;
    }

    public static boolean isOff(String text) {
        return text == null || text.isBlank();
    }

    // No user name, query or fragment: youtube-source adds its own paths to the address, and the password goes apart.
    private static Link link(String text) {
        if (isOff(text)) return null;
        String typed = text.strip();
        if (!typed.regionMatches(true, 0, "http", 0, 4) || typed.indexOf('?') >= 0 || typed.indexOf('#') >= 0) {
            return null;
        }
        Link link = Link.parse(typed);
        return link == null || link.hasUserInfo() ? null : link;
    }

    @Override
    public String toString() {
        return address;
    }
}
