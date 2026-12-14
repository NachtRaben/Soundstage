package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

public record MediaProbe(long durationMillis, boolean hasAudio, boolean hasVideo, int videoHeight,
                         double videoFrameRate, List<Sound> sounds, VideoColour colour, List<Subtitle> subtitles,
                         int videoWidth, String audioKey, VideoFormat format) {

    public record VideoFormat(String codecName, String pixelFormat, long bitsPerSecond, int bFrames) {
        public static final VideoFormat UNKNOWN = new VideoFormat(null, null, 0, -1);
    }

    public VideoCodec videoCodec() {
        return VideoCodec.ofFfmpeg(format.codecName());
    }

    public static final long UNKNOWN_DURATION = Long.MAX_VALUE;

    public record Sound(int index, int channels, String language, boolean isDefault, String title,
                        boolean commentary, boolean description) {
        public Sound(int index, int channels, String language, boolean isDefault) {
            this(index, channels, language, isDefault, null, false, false);
        }

        public AudioChoice.Kind kind() {
            return commentary ? AudioChoice.Kind.COMMENTARY
                    : description ? AudioChoice.Kind.DESCRIPTION : AudioChoice.Kind.MAIN;
        }
    }

    public record AudioEntry(String key, String label, String language, AudioChoice.Kind kind, List<Sound> sounds) {
        public AudioEntry {
            sounds = List.copyOf(sounds);
        }

        // The flagged stream first; another stereo stream of the entry is its stereo mix, which beats a fold-down.
        Optional<Sound> stereo() {
            Optional<Sound> mix = first(sound -> sound.channels() == 2);
            return mix.isPresent() ? mix : first(sound -> true);
        }

        // Five channels or more, as the surround tap takes them: a 5.0 is surround with no LFE.
        Optional<Sound> surround() {
            return first(sound -> sound.channels() >= SurroundBuffer.CHANNELS - 1);
        }

        private Optional<Sound> first(Predicate<Sound> fits) {
            for (Sound sound : sounds) {
                if (sound.isDefault() && fits.test(sound)) return Optional.of(sound);
            }
            for (Sound sound : sounds) {
                if (fits.test(sound)) return Optional.of(sound);
            }
            return Optional.empty();
        }
    }

    public MediaProbe {
        sounds = List.copyOf(sounds);
        subtitles = subtitles == null ? List.of() : List.copyOf(subtitles);
        colour = colour == null ? VideoColour.UNSTATED : colour;
        format = format == null ? VideoFormat.UNKNOWN : format;
    }

    public int pictureWidth() {
        return videoWidth > 0 ? videoWidth : PictureSize.sixteenByNineWidth(videoHeight);
    }

    public MediaProbe withoutPicture() {
        return new MediaProbe(durationMillis, hasAudio, false, 0, 0, sounds, VideoColour.UNSTATED, subtitles, 0,
                audioKey,
                VideoFormat.UNKNOWN);
    }

    public MediaProbe withAudio(String key) {
        return new MediaProbe(durationMillis, hasAudio, hasVideo, videoHeight, videoFrameRate, sounds, colour,
                subtitles,
                videoWidth, key, format);
    }

    public Optional<Sound> sound() {
        return playedEntry().flatMap(AudioEntry::stereo);
    }

    public List<AudioEntry> audioEntries() {
        Map<String, List<Sound>> groups = new LinkedHashMap<>();
        for (Sound sound : sounds) groups.computeIfAbsent(entryOf(sound), group -> new ArrayList<>()).add(sound);
        List<AudioEntry> entries = new ArrayList<>(groups.size());
        for (List<Sound> group : groups.values()) {
            Sound first = group.get(0);
            entries.add(new AudioEntry("a:" + first.index(), AudioChoice.mediaLabel(first.language(), first.title(),
                    first.kind()), first.language(), first.kind(), group));
        }
        return entries;
    }

    public List<AudioChoice.Entry> audioChoices() {
        List<AudioEntry> entries = audioEntries();
        if (entries.isEmpty()) return List.of();
        AudioEntry original = original(entries);
        List<AudioChoice.Entry> choices = new ArrayList<>(entries.size());
        for (AudioEntry entry : entries) {
            String language = AudioChoice.languageTag(entry.language());
            boolean perTrack = entry.kind() != AudioChoice.Kind.MAIN || language == null;
            choices.add(new AudioChoice.Entry(entry.key(), entry.label(), language, perTrack, entry == original));
        }
        return choices;
    }

    private static AudioEntry original(List<AudioEntry> entries) {
        for (AudioEntry entry : entries) {
            if (entry.kind() == AudioChoice.Kind.MAIN && entry.sounds().stream().anyMatch(Sound::isDefault)) {
                return entry;
            }
        }
        for (AudioEntry entry : entries) {
            if (entry.kind() == AudioChoice.Kind.MAIN) return entry;
        }
        return entries.get(0);
    }

    private Optional<AudioEntry> playedEntry() {
        List<AudioEntry> entries = audioEntries();
        if (entries.isEmpty()) return Optional.empty();
        if (audioKey != null) {
            for (AudioEntry entry : entries) {
                if (entry.key().equals(audioKey)) return Optional.of(entry);
            }
        }
        return Optional.of(original(entries));
    }

    private static String entryOf(Sound sound) {
        String language = LanguageMatch.language(sound.language());
        String region = language == null ? null : LanguageMatch.region(sound.language());
        String spoken = language == null ? "" : region == null ? language : language + "-" + region;
        String own = sound.kind() == AudioChoice.Kind.MAIN ? AudioChoice.ownTitle(sound.title(), sound.language())
                : sound.title();
        String title = own == null ? "" : own.strip().toLowerCase(Locale.ROOT);
        return sound.kind() + "\u0000" + spoken + "\u0000" + title;
    }

    public record Subtitle(int index, String codec, String language, boolean isDefault, boolean forced,
                           String title) {
        public Subtitle(int index, String codec, String language, boolean isDefault, boolean forced) {
            this(index, codec, language, isDefault, forced, null);
        }

        String languageKey() {
            return MediaProbe.languageKey(language);
        }

        public boolean isText() {
            return TEXT_CODECS.contains(codec == null ? "" : codec.toLowerCase(Locale.ROOT));
        }

        // Blu-ray and DVD subtitles, which the server decodes into pictures.
        public boolean isPicture() {
            return PICTURE_CODECS.contains(codec == null ? "" : codec.toLowerCase(Locale.ROOT));
        }

        public boolean isShown() {
            return isText() || isPicture();
        }
    }

    private static final Set<String> PICTURE_CODECS = Set.of("hdmv_pgs_subtitle", "dvd_subtitle");

    private static final Set<String> TEXT_CODECS =
            Set.of("subrip", "ass", "ssa", "mov_text", "webvtt", "text");

    private static String languageKey(String language) {
        if (language == null || language.isBlank()) return null;
        String key = language.strip().toLowerCase(Locale.ROOT);
        return key.equals("und") ? null : key;
    }

    // Auto, by the one rule every source's subtitles follow.
    public Optional<Subtitle> subtitle(String playerLanguage) {
        List<Subtitle> shown = shownSubtitles();
        return SubtitleChoice.autoIndex(shown.size(), i -> shown.get(i).language(), i -> shown.get(i).isDefault(),
                i -> shown.get(i).forced(), playerLanguage).map(shown::get);
    }

    public Optional<Subtitle> subtitle() {
        return subtitle(null);
    }

    public List<Subtitle> shownSubtitles() {
        return subtitles.stream().filter(Subtitle::isShown).toList();
    }

    public Optional<Sound> surroundSound() {
        return playedEntry().flatMap(AudioEntry::surround);
    }

    static final long LEAST_PLAUSIBLE_BITS = 16_000;
}
