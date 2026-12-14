package com.nachtraben.soundstage.api;

import java.util.Objects;

/**
 * One sound track of an item, described by the facts its file or server gives. Soundstage names the track for each
 * player in that player's own language from these facts, so an add-on passes no name of its own.
 *
 * <p>Immutable and safe to share between threads. Made through {@link #builder(int)}; no accessor returns null.
 */
public final class AudioOption {
    private final int index;
    private final String language;
    private final int channels;
    private final String title;
    private final boolean isDefault;

    private AudioOption(Builder builder) {
        index = builder.index;
        language = builder.language;
        channels = builder.channels;
        title = builder.title;
        isDefault = builder.isDefault;
    }

    /**
     * @param index the track's number in the item's own file, which {@link ShapedRequest#audioTrack()} names back;
     *              Soundstage leaves out a negative number and a number given twice
     */
    public static Builder builder(int index) {
        return new Builder(index);
    }

    /** The track's number in the item's own file. */
    public int index() {
        return index;
    }

    /** The track's language as the file gives it, such as "en", "eng" or "es-419"; "" when unknown. */
    public String language() {
        return language;
    }

    /** How many sound channels the track has, 6 for 5.1; 0 when unknown. */
    public int channels() {
        return channels;
    }

    /**
     * The track's own name as the file gives it, such as "Commentary", without its language or channel layout;
     * "" when it has none.
     */
    public String title() {
        return title;
    }

    /** Whether the file flags this track as the one to play by default. */
    public boolean isDefault() {
        return isDefault;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AudioOption that && index == that.index && channels == that.channels
                && isDefault == that.isDefault && language.equals(that.language) && title.equals(that.title);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, language, channels, title, isDefault);
    }

    @Override
    public String toString() {
        return "AudioOption[" + index + ", " + language + ", " + channels + " channels, " + title
                + (isDefault ? ", default]" : "]");
    }

    /** Collects an {@link AudioOption}'s parts; a part not set keeps the default its setter names. */
    public static final class Builder {
        private final int index;
        private String language = "";
        private int channels;
        private String title = "";
        private boolean isDefault;

        private Builder(int index) {
            this.index = index;
        }

        /** The language as the file gives it; default "", unknown. Null reads as "". */
        public Builder language(String tag) {
            language = tag == null ? "" : tag;
            return this;
        }

        /** The number of sound channels; default 0, unknown. */
        public Builder channels(int count) {
            channels = Math.max(0, count);
            return this;
        }

        /** The track's own name, without its language or layout; default "". Null reads as "". */
        public Builder title(String text) {
            title = text == null ? "" : text;
            return this;
        }

        /** Whether the file flags the track as its default; default false. */
        public Builder defaultTrack(boolean value) {
            isDefault = value;
            return this;
        }

        public AudioOption build() {
            return new AudioOption(this);
        }
    }
}
