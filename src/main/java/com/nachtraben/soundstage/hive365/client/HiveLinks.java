package com.nachtraben.soundstage.hive365.client;

import dev.armadeus.armalib.ui.UiLinks;

import java.net.URI;
import java.util.Map;

// The station's own links, fixed here; each opens only after the game's own "Open this link?" question.
public final class HiveLinks {
    private static final Map<String, String> LINKS = Map.of(
            "link-discord", "https://discord.gg/hive365",
            "link-dj", "https://docs.google.com/forms/d/e/"
                    + "1FAIpQLSf_8A-9uqbmu6G0HgfFJlR0sool9kNMBeI6H-dD9Y14mQx5vA/viewform",
            "link-ingame", "https://hive365.radio/downloads",
            "link-privacy", "https://hive365.radio/privacy");

    private HiveLinks() {
    }

    public static boolean has(String id) {
        return LINKS.containsKey(id);
    }

    public static void open(String id) {
        String url = LINKS.get(id);
        if (url != null) UiLinks.confirm(URI.create(url));
    }

    // A news post's own address, only when it is an https link.
    public static void openPost(String url) {
        if (url == null || !url.startsWith("https://")) return;
        try {
            UiLinks.confirm(URI.create(url));
        } catch (IllegalArgumentException ignored) {
        }
    }
}
