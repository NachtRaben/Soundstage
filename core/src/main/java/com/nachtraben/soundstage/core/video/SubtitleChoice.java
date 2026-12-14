package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.PlayerText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

public final class SubtitleChoice {

    public static final String AUTO = "auto";
    public static final String OFF = "off";

    public record Option(String key, String label) {}

    private SubtitleChoice() {}

    public static Optional<String> resolve(String choice, List<Option> options, String autoKey) {
        if (OFF.equals(choice)) return Optional.empty();
        if (choice != null && !AUTO.equals(choice)) {
            for (Option option : options) {
                if (option.key().equals(choice)) return Optional.of(choice);
            }
        }
        return Optional.ofNullable(autoKey);
    }

    // Auto: a track in the player's language that is not forced, else the one flagged default (a forced one only when
    // the film has no ordinary track), else none; never an arbitrary first track.
    public static Optional<Integer> autoIndex(int count, IntFunction<String> language, IntPredicate isDefault,
                                              IntPredicate forced, String playerLanguage) {
        List<Integer> candidates = new ArrayList<>();
        boolean ordinary = false;
        for (int i = 0; i < count; i++) {
            if (forced.test(i)) continue;
            ordinary = true;
            if (language.apply(i) != null) candidates.add(i);
        }
        Optional<Integer> mine = LanguageMatch.best(playerLanguage, candidates, language::apply);
        if (mine.isPresent()) return mine;
        for (int i = 0; i < count; i++) {
            if (isDefault.test(i) && !(ordinary && forced.test(i))) return Optional.of(i);
        }
        return Optional.empty();
    }

    public static String next(String current, List<Option> options) {
        if (current == null || AUTO.equals(current)) return OFF;
        if (OFF.equals(current)) return options.isEmpty() ? AUTO : options.get(0).key();
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).key().equals(current)) {
                return i + 1 < options.size() ? options.get(i + 1).key() : AUTO;
            }
        }
        return AUTO;
    }

    public static String describe(String choice, List<Option> options, String autoKey) {
        if (OFF.equals(choice)) return "Off";
        if (choice != null && !AUTO.equals(choice)) {
            for (Option option : options) {
                if (option.key().equals(choice)) return option.label();
            }
        }
        String picked = autoKey == null ? "none" : label(autoKey, options);
        return "Auto (" + picked + ")";
    }

    private static String label(String key, List<Option> options) {
        for (Option option : options) {
            if (option.key().equals(key)) return option.label();
        }
        return key;
    }

    public static String mediaLabel(String language, String title, boolean forced) {
        return mediaLabel(language, title, forced, null);
    }

    public static final String LABEL = "gui.soundstage.track.subtitle";
    public static final String UNKNOWN_LANGUAGE = "gui.soundstage.track.unknown_language";
    public static final String TITLED = "gui.soundstage.track.titled";
    public static final String KIND = "gui.soundstage.track.kind";
    public static final String FORCED = "gui.soundstage.track.forced";

    // The name each player reads, in their own language: kind names a track that is not plain text, such as
    // "Blu-ray" for a film's picture subtitles.
    public static String mediaLabel(String language, String title, boolean forced, String kind) {
        String name = languageName(language);
        String shown = cleanTitle(title);
        boolean titled = !shown.isEmpty() && addsSomething(shown, name);
        return PlayerText.of(LABEL, name == null ? PlayerText.nested(UNKNOWN_LANGUAGE) : PlayerText.language(language),
                titled ? PlayerText.nested(TITLED, shown) : "", kind != null ? PlayerText.nested(KIND, kind) : "",
                forced ? PlayerText.nested(FORCED) : "").encode();
    }

    static final int MAX_TITLE = 64;

    // Formats a ripped file's track titles often name ("US - English - SUBRIP"), which tell a player nothing.
    private static final Set<String> FORMATS = Set.of("SUBRIP", "SRT", "ASS", "SSA", "PGS", "SUP", "VOBSUB", "DVDSUB",
            "WEBVTT", "VTT", "HDMV", "TX3G", "MOV_TEXT", "TEXT", "UTF", "UTF8", "SUB", "SUBS", "SUBTITLE", "SUBTITLES");

    // A title says something only with a word that is not the language, a language or region code, or a format.
    static boolean addsSomething(String title, String languageName) {
        String language = languageName == null ? "" : languageName.toUpperCase(Locale.ROOT);
        for (String word : title.split("[^\\p{L}\\p{N}_]+")) {
            if (word.isEmpty()) continue;
            String upper = word.toUpperCase(Locale.ROOT);
            if (FORMATS.contains(upper) || language.contains(upper)) continue;
            boolean code = word.length() == 2
                    || word.length() == 3 && languageName(word.toLowerCase(Locale.ROOT)) != null;
            if (word.equals(upper) && code) continue;
            return true;
        }
        return false;
    }

    // A file's or stream's own title, by code point, without control or direction characters that could garble or
    // reorder the menu; a character outside the basic plane stays, a lone half of one goes.
    static String cleanTitle(String title) {
        if (title == null) return "";
        StringBuilder out = new StringBuilder(Math.min(title.length(), MAX_TITLE));
        for (int i = 0; i < title.length() && out.length() < MAX_TITLE; ) {
            int c = title.codePointAt(i);
            i += Character.charCount(c);
            int type = Character.getType(c);
            if (c == '\n' || !CueParser.shown(c) || type == Character.FORMAT && !CueParser.mark(c)
                    || type == Character.SURROGATE || type == Character.PRIVATE_USE) {
                continue;
            }
            out.appendCodePoint(c);
        }
        return out.toString().strip();
    }

    // Three-letter codes to the two-letter ones Java names, the bibliographic forms films often carry included.
    private static final Map<String, String> ISO3 = new HashMap<>();

    static {
        for (String two : Locale.getISOLanguages()) {
            @SuppressWarnings("deprecation")
            Locale locale = new Locale(two);
            try {
                ISO3.put(locale.getISO3Language(), two);
            } catch (MissingResourceException ignored) {
            }
        }
        ISO3.putIfAbsent("ger", "de");
        ISO3.putIfAbsent("fre", "fr");
        ISO3.putIfAbsent("dut", "nl");
        ISO3.putIfAbsent("chi", "zh");
        ISO3.putIfAbsent("cze", "cs");
        ISO3.putIfAbsent("gre", "el");
        ISO3.putIfAbsent("per", "fa");
        ISO3.putIfAbsent("rum", "ro");
        ISO3.putIfAbsent("slo", "sk");
        ISO3.putIfAbsent("ice", "is");
        ISO3.putIfAbsent("arm", "hy");
        ISO3.putIfAbsent("baq", "eu");
        ISO3.putIfAbsent("geo", "ka");
        ISO3.putIfAbsent("mac", "mk");
        ISO3.putIfAbsent("may", "ms");
        ISO3.putIfAbsent("alb", "sq");
        ISO3.putIfAbsent("bur", "my");
        ISO3.putIfAbsent("wel", "cy");
        ISO3.putIfAbsent("tib", "bo");
    }

    static String languageName(String language) {
        return languageName(language, Locale.ENGLISH);
    }

    // The language's name in the reader's own words, capitalised as a menu shows it; null when Java has none.
    public static String languageName(String language, Locale reader) {
        if (language == null || language.isBlank()) return null;
        String base = LanguageTag.base(language);
        if (base == null || base.equals("und")) return null;
        String two = base.length() == 3 ? ISO3.get(base) : base.length() == 2 ? base : null;
        if (two == null) return null;
        @SuppressWarnings("deprecation") Locale locale = new Locale(two);
        Locale words = reader == null ? Locale.ENGLISH : reader;
        String name = locale.getDisplayLanguage(words);
        if (name.isEmpty() || name.equalsIgnoreCase(two) || name.equalsIgnoreCase(base)) return null;
        return name.substring(0, 1).toUpperCase(words) + name.substring(1);
    }

    public static final class Memory {
        private static final int CAPACITY = 256;
        private final Map<String, String> choices = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > CAPACITY;
            }
        };

        public synchronized String get(String identifier) {
            if (identifier == null) return AUTO;
            return choices.getOrDefault(identifier, AUTO);
        }

        public synchronized void put(String identifier, String choice) {
            if (identifier == null) return;
            if (choice == null || AUTO.equals(choice)) choices.remove(identifier);
            else choices.put(identifier, choice);
        }
    }
}
