package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.PlayerText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class AudioChoice {

    public static final String DEFAULT = "default";

    public static final String LANGUAGE = "lang:";

    public static final String LABEL = "gui.soundstage.track.audio";
    public static final String UNLABELLED = "gui.soundstage.track.unlabelled";
    public static final String REGION = "gui.soundstage.track.region";
    public static final String COMMENTARY = "gui.soundstage.track.commentary";
    public static final String DESCRIPTION = "gui.soundstage.track.audio_description";
    public static final String SURROUND = "gui.soundstage.track.surround";
    public static final String STEREO = "gui.soundstage.track.stereo";
    public static final String MONO = "gui.soundstage.track.mono";
    public static final String CHANNELS = "gui.soundstage.track.channels";

    public enum Kind {
        MAIN,
        COMMENTARY,
        DESCRIPTION
    }

    public record Option(String key, String label) {}

    public record Entry(String key, String label, String language, boolean perTrack, boolean original) {
        public String choiceKey() {
            return perTrack ? key : LANGUAGE + language;
        }
    }

    public record Offer(List<Option> options, String selected, String defaultLabel, String missingLanguage) {
        public Offer {
            options = List.copyOf(options);
            selected = selected == null ? DEFAULT : selected;
        }

        public boolean shown() {
            return options.size() > 1 || selected.startsWith(LANGUAGE);
        }
    }

    private AudioChoice() {}

    public static String resolve(List<Entry> entries, String language, String trackChoice) {
        if (entries == null || entries.isEmpty()) return null;
        if (trackChoice != null) {
            for (Entry entry : entries) {
                if (entry.perTrack() && entry.key().equals(trackChoice)) return entry.key();
            }
        }
        Entry spoken = spoken(entries, language);
        return spoken != null ? spoken.key() : original(entries).key();
    }

    public static Entry original(List<Entry> entries) {
        for (Entry entry : entries) {
            if (entry.original()) return entry;
        }
        for (Entry entry : entries) {
            if (!entry.perTrack()) return entry;
        }
        return entries.get(0);
    }

    static Entry spoken(List<Entry> entries, String language) {
        if (language == null) return null;
        String wanted = languageTag(language);
        if (wanted == null) return null;
        for (Entry entry : entries) {
            if (!entry.perTrack() && wanted.equals(entry.language())) return entry;
        }
        for (Entry entry : entries) {
            if (!entry.perTrack() && LanguageMatch.sameLanguage(entry.language(), wanted)) return entry;
        }
        return null;
    }

    public static Offer offer(List<Entry> entries, String language, String trackChoice) {
        List<Entry> known = entries == null ? List.of() : entries;
        Map<String, Option> options = new LinkedHashMap<>();
        for (Entry entry : known) options.putIfAbsent(entry.choiceKey(), new Option(entry.choiceKey(), entry.label()));
        String defaultLabel = known.isEmpty() ? null : original(known).label();
        if (trackChoice != null) {
            for (Entry entry : known) {
                if (entry.perTrack() && entry.key().equals(trackChoice)) {
                    return new Offer(new ArrayList<>(options.values()), trackChoice, defaultLabel, null);
                }
            }
        }
        String wanted = languageTag(language);
        if (wanted == null) return new Offer(new ArrayList<>(options.values()), DEFAULT, defaultLabel, null);
        Entry spoken = spoken(known, wanted);
        if (spoken != null) return new Offer(new ArrayList<>(options.values()), spoken.choiceKey(), defaultLabel, null);
        return new Offer(new ArrayList<>(options.values()), LANGUAGE + wanted, defaultLabel, languageLabel(wanted));
    }

    public static boolean accepts(Offer offer, String key) {
        if (offer == null || key == null) return false;
        if (key.equals(DEFAULT) || key.equals(offer.selected())) return true;
        for (Option option : offer.options()) {
            if (option.key().equals(key)) return true;
        }
        return false;
    }

    public static String label(String key, List<Option> options) {
        for (Option option : options) {
            if (option.key().equals(key)) return option.label();
        }
        return key;
    }

    // For a log line: the track's key and the language it was offered in.
    public static String logName(String key, List<Entry> entries) {
        for (Entry entry : entries) {
            if (entry.key().equals(key)) return entry.language() == null ? key : key + " (" + entry.language() + ")";
        }
        return key;
    }

    public static String languageTag(String raw) {
        String[] parts = LanguageTag.parts(raw);
        if (parts.length == 0) return null;
        String language = LanguageMatch.language(parts[0]);
        if (language == null) return null;
        StringBuilder tag = new StringBuilder(language);
        for (int i = 1; i < parts.length; i++) {
            String part = parts[i];
            boolean script = part.length() == 4 && part.chars().allMatch(Character::isLetter);
            boolean region = part.length() == 2 && part.chars().allMatch(Character::isLetter)
                    || part.length() == 3 && part.chars().allMatch(Character::isDigit);
            if (script || region) tag.append('-').append(part.toLowerCase(Locale.ROOT));
        }
        return tag.toString();
    }

    public static String languageLabel(String tag) {
        return mediaLabel(tag, null, Kind.MAIN, 0);
    }

    public static String mediaLabel(String language, String title, Kind kind) {
        return mediaLabel(language, title, kind, 0);
    }

    // The name each player reads, in their own language; channels is 0 when the file does not say.
    public static String mediaLabel(String language, String title, Kind kind, int channels) {
        String name;
        String region = "";
        if (SubtitleChoice.languageName(language) != null) {
            name = PlayerText.language(language);
            String code = LanguageMatch.region(language);
            if (code != null) region = PlayerText.nested(REGION, code.toUpperCase(Locale.ROOT));
        } else if (LanguageMatch.language(language) != null) {
            name = PlayerText.plain(language.strip());
        } else {
            name = PlayerText.nested(UNLABELLED);
        }
        String role = kind == Kind.COMMENTARY ? PlayerText.nested(COMMENTARY)
                : kind == Kind.DESCRIPTION ? PlayerText.nested(DESCRIPTION) : "";
        String shown = SubtitleChoice.cleanTitle(title);
        boolean titled = !shown.isEmpty() && (kind != Kind.MAIN || ownTitle(shown, language) != null);
        return PlayerText.of(LABEL, name, region, layout(channels), role,
                titled ? PlayerText.nested(SubtitleChoice.TITLED, shown) : "").encode();
    }

    static String layout(int channels) {
        if (channels == 8) return PlayerText.nested(SURROUND, "7.1");
        if (channels == 6) return PlayerText.nested(SURROUND, "5.1");
        if (channels == 2) return PlayerText.nested(STEREO);
        if (channels == 1) return PlayerText.nested(MONO);
        return channels > 0 ? PlayerText.nested(CHANNELS, channels) : "";
    }

    // Words a sound's title uses for its format and layout, which say nothing of what it holds.
    private static final Set<String> FORMAT_WORDS = Set.of("stereo", "mono", "surround", "downmix", "channel",
            "channels", "ch", "dolby", "digital", "plus", "atmos", "truehd", "true", "hd", "ma", "hr", "es", "dts",
            "dd", "ddp", "ac", "eac", "aac", "he", "lc", "flac", "pcm", "lpcm", "opus", "vorbis", "mp", "alac",
            "lossless", "core", "audio", "sound", "track", "main", "original", "default", "kbps", "khz", "bit", "thx");

    // A title naming more than its sound's format and language marks the track as its own, such as a commentary the
    // file does not flag; null when it says nothing more.
    static String ownTitle(String title, String language) {
        if (title == null || title.isBlank()) return null;
        String name = SubtitleChoice.languageName(language);
        List<String> named = name == null ? List.of() : words(name);
        for (String word : words(title)) {
            if (word.length() > 1 && !FORMAT_WORDS.contains(word) && !named.contains(word)) return title.strip();
        }
        return null;
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            if (Character.isLetter(c)) {
                word.append(c);
            } else if (!word.isEmpty()) {
                words.add(word.toString().toLowerCase(Locale.ROOT));
                word.setLength(0);
            }
        }
        return words;
    }
}
