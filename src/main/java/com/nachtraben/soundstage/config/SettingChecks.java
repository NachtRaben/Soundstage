package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.core.UrlPolicy;
import com.nachtraben.soundstage.core.YoutubeCipherService;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

// What a change made on the operators' page must also meet, beyond its type and bounds. The file itself is read as
// written; these hold only what is typed in game.
public final class SettingChecks {

    public static final int MAX_TEXT = 1024;
    public static final int MAX_LIST_ENTRIES = 64;
    public static final int MAX_PATTERN_LENGTH = 300;

    public static final List<String> YOUTUBE_CLIENT_CANDIDATES = List.of(
            "IosWithThumbnail", "AndroidWithThumbnail", "AndroidVrWithThumbnail", "MusicWithThumbnail",
            "WebWithThumbnail", "MWebWithThumbnail", "WebEmbeddedWithThumbnail", "AndroidMusicWithThumbnail",
            "Ios", "Android", "AndroidVr", "Music", "Web", "MWeb", "WebEmbedded", "AndroidMusic", "Tv");

    public static final List<String> RESAMPLING_STEPS = List.of("low", "medium", "high");
    public static final List<String> HEIGHT_STEPS = List.of("144", "240", "360", "480", "720", "1080");

    private SettingChecks() {}

    public static String problem(String problem, Object... args) {
        return PlayerText.of("gui.soundstage.server_settings.problem." + problem, args).encode();
    }

    public static String reachCap(Integer blocks) {
        return blocks == null || ReachLimit.valid(blocks) ? null : problem("reach_cap", ReachLimit.MIN, ReachLimit.MAX);
    }

    public static String text(String value) {
        if (value.length() > MAX_TEXT) return problem("too_long", MAX_TEXT);
        if (hasControl(value)) return problem("control");
        return null;
    }

    public static String patterns(List<String> list) {
        return entries(list, entry -> {
            if (entry.length() > MAX_PATTERN_LENGTH) return problem("pattern_too_long", MAX_PATTERN_LENGTH);
            try {
                Pattern.compile(entry, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                return problem("bad_pattern", entry, e.getDescription());
            }
            if (!UrlPolicy.ascii(entry)) return problem("bad_pattern", entry, UrlPolicy.NOT_ASCII);
            return null;
        });
    }

    // Empty turns the service off; otherwise an http or https address alone, as the password is a setting apart.
    public static String cipherAddress(String value) {
        String text = text(value);
        if (text != null) return text;
        return YoutubeCipherService.acceptable(value) ? null : problem("address");
    }

    public static String youtubeClients(List<String> list, Predicate<String> known) {
        return entries(list, entry -> known.test(entry) ? null : problem("unknown_client", entry));
    }

    // An encoder's name as the media module gives it: lower-case letters, digits and dashes.
    public static String encoderNames(List<String> list) {
        return entries(list, entry -> {
            if (entry.length() > 40) return problem("choose", "nvenc, libavcodec, openh264");
            for (int i = 0; i < entry.length(); i++) {
                char c = entry.charAt(i);
                if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-')) {
                    return problem("choose", "nvenc, libavcodec, openh264");
                }
            }
            return null;
        });
    }

    private interface Entry {
        String problem(String entry);
    }

    private static String entries(List<String> list, Entry rule) {
        if (list.size() > MAX_LIST_ENTRIES) return problem("too_many", MAX_LIST_ENTRIES);
        for (String entry : list) {
            if (entry.isBlank()) return problem("entry_empty");
            if (hasControl(entry)) return problem("entry_control");
            String problem = rule.problem(entry);
            if (problem != null) return problem;
        }
        return null;
    }

    private static boolean hasControl(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isISOControl(text.charAt(i))) return true;
        }
        return false;
    }
}
