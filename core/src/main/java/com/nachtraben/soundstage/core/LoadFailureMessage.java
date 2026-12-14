package com.nachtraben.soundstage.core;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class LoadFailureMessage {

    private LoadFailureMessage() {}

    public static final String GENERIC = "chat.soundstage.load_failed";
    public static final String AGE_RESTRICTED = "chat.soundstage.load_failed.age_restricted";
    public static final String BLOCKED = "chat.soundstage.load_failed.blocked";
    public static final String SIGN_IN = "chat.soundstage.load_failed.sign_in";
    public static final String UNAVAILABLE = "chat.soundstage.load_failed.unavailable";
    public static final String SOURCE_FAILING = "chat.soundstage.load_failed.source_failing";
    public static final String SAID = "chat.soundstage.load_failed.said";
    public static final String WEB_LINKS_OFF = "chat.soundstage.load_failed.web_links_off";
    public static final String NO_MATCHES = "chat.soundstage.load_failed.no_matches";

    public static final int MAX_PASSTHROUGH_LENGTH = 100;

    private static final String SIGN_IN_SOURCE = "youtube";

    // Soundstage's own refusals are English in the log; each player reads them in their own language.
    // Whole words: "age" and "restrict" also sit inside "page", "message" and "restriction-free".
    private static final Pattern AGE_LIMIT =
            Pattern.compile("\\bage[- ]?restrict|\\bconfirm your age\\b|\\binappropriate for some users\\b");

    public static final String REFUSED_LINK = "That URL is not permitted on this server.";
    public static final String UNPLAYABLE_TYPE = "This server can't play that type of file.";
    // For the log beside UNPLAYABLE_TYPE: the operator's way to fix it.
    public static final String UNPLAYABLE_TYPE_HINT = "An operator may need to allow the codec pack's download on the "
            + "Video and audio decoders page, or set media.ffmpegFolder in config/armalib-media-server.aon.";

    public static final Map<String, String> KNOWN = Map.ofEntries(
            Map.entry(REFUSED_LINK, "chat.soundstage.refused.url"),
            Map.entry("That library item could not be found.", "chat.soundstage.load_failed.library_item_missing"),
            Map.entry("That library item is not a file this server can play.",
                    "chat.soundstage.load_failed.library_item_unplayable"),
            Map.entry("That library item can no longer be played.", "chat.soundstage.load_failed.library_item_gone"),
            Map.entry("Media files are turned off on this server.", "chat.soundstage.load_failed.media_off"),
            Map.entry("Name a media file by its file name alone, like media:clip.mp4.",
                    "chat.soundstage.load_failed.media_name"),
            Map.entry("There is no file by that name in the media folder.",
                    "chat.soundstage.load_failed.media_missing"),
            Map.entry("The server can't read that file.", "chat.soundstage.load_failed.media_not_readable"),
            Map.entry("That media file has no sound or picture to play.", "chat.soundstage.load_failed.media_empty"),
            Map.entry("That media file has no sound to play.", "chat.soundstage.load_failed.media_silent"),
            Map.entry("That media file is no longer in the media folder.", "chat.soundstage.load_failed.media_gone"),
            Map.entry("That URL cannot be played.", "chat.soundstage.load_failed.url_unplayable"),
            Map.entry("That file has no picture or sound to play.", "chat.soundstage.load_failed.file_empty"),
            Map.entry(UNPLAYABLE_TYPE, "chat.soundstage.load_failed.type_unplayable"),
            Map.entry("The file could not be read.", "chat.soundstage.load_failed.file_unreadable"),
            Map.entry("That stream could not be played.", "chat.soundstage.load_failed.stream_unplayable"),
            Map.entry("That video could not be read.", "chat.soundstage.load_failed.video_unreadable"),
            Map.entry("That Twitch video is not available.", "chat.soundstage.load_failed.twitch_video_unavailable"),
            Map.entry("That Twitch video could not be loaded.", "chat.soundstage.load_failed.twitch_video_failed"),
            Map.entry("This server can't play that video's sound.",
                    "chat.soundstage.load_failed.video_sound_unplayable"));

    // A private video's "Sign in if you've been granted access" is the video's own, not YouTube asking the server.
    public static boolean looksLikeAuthFailure(String source, String raw) {
        if (!SIGN_IN_SOURCE.equals(source) || raw == null || raw.isBlank()) return false;
        String lower = raw.toLowerCase(Locale.ROOT);
        if (unavailable(lower)) return false;
        return lower.contains("sign in") || lower.contains("not a bot") || lower.contains("login required")
                || lower.contains("requires login");
    }

    private static boolean unavailable(String lower) {
        return lower.contains("unavailable") || lower.contains("not available") || lower.contains("private")
                || lower.contains("removed");
    }

    public static PlayerText forPlayer(String source, String raw) {
        if (raw == null || raw.isBlank()) {
            return PlayerText.of(GENERIC);
        }
        String known = KNOWN.get(raw.strip());
        if (known != null) return PlayerText.of(known);

        String lower = raw.toLowerCase(Locale.ROOT);

        if (AGE_LIMIT.matcher(lower).find()) {
            return PlayerText.of(AGE_RESTRICTED);
        }
        if (lower.contains("copyright") || lower.contains("blocked in")) {
            return PlayerText.of(BLOCKED);
        }
        if (unavailable(lower)) {
            return PlayerText.of(UNAVAILABLE);
        }
        if (looksLikeAuthFailure(source, raw)) {
            return PlayerText.of(SIGN_IN);
        }
        if (lower.contains("no supported formats") || lower.contains("all clients failed")
                || lower.contains("sig function")) {
            return PlayerText.of(SOURCE_FAILING);
        }

        String firstLine = raw.split("\\R", 2)[0].trim();
        if (firstLine.length() <= MAX_PASSTHROUGH_LENGTH && firstLine.length() == raw.trim().length()) {
            return PlayerText.of(SAID, PlayerText.plain(firstLine));
        }
        return PlayerText.of(GENERIC);
    }

    public static PlayerText noMatches(String identifier, boolean webLinksEnabled) {
        if (!webLinksEnabled && isWebLink(identifier)) return PlayerText.of(WEB_LINKS_OFF);
        return PlayerText.of(NO_MATCHES, PlayerText.plain(identifier));
    }

    private static boolean isWebLink(String identifier) {
        if (identifier == null) return false;
        String lower = identifier.strip().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("icy://");
    }
}
