package com.nachtraben.soundstage.api;

import java.util.Objects;

/**
 * A subtitle track drawn as pictures inside the item's own file, which Soundstage reads from that file. Soundstage
 * names the track for each player in that player's own language from these facts.
 *
 * <p>Immutable and safe to share between threads. Made through {@link #builder(int)}; no accessor returns null.
 */
public final class PictureSubtitle {
    private final int index;
    private final String language;
    private final String title;
    private final boolean isDefault;
    private final boolean forced;

    private PictureSubtitle(Builder builder) {
        index = builder.index;
        language = builder.language;
        title = builder.title;
        isDefault = builder.isDefault;
        forced = builder.forced;
    }

    /**
     * @param index the track's number in the item's own file; Soundstage leaves out a negative number and a number
     *              given twice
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

    /** The track's own name as the file gives it, such as "SDH", without its language; "" when it has none. */
    public String title() {
        return title;
    }

    /** Whether the file flags this track as the one to show by default. */
    public boolean isDefault() {
        return isDefault;
    }

    /** Whether the track holds only the lines a viewer needs whatever their language, such as signs. */
    public boolean forced() {
        return forced;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PictureSubtitle that && index == that.index && isDefault == that.isDefault
                && forced == that.forced && language.equals(that.language) && title.equals(that.title);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, language, title, isDefault, forced);
    }

    @Override
    public String toString() {
        return "PictureSubtitle[" + index + ", " + language + ", " + title + (isDefault ? ", default" : "")
                + (forced ? ", forced]" : "]");
    }

    /** Collects a {@link PictureSubtitle}'s parts; a part not set keeps the default its setter names. */
    public static final class Builder {
        private final int index;
        private String language = "";
        private String title = "";
        private boolean isDefault;
        private boolean forced;

        private Builder(int index) {
            this.index = index;
        }

        /** The language as the file gives it; default "", unknown. Null reads as "". */
        public Builder language(String tag) {
            language = tag == null ? "" : tag;
            return this;
        }

        /** The track's own name, without its language; default "". Null reads as "". */
        public Builder title(String text) {
            title = text == null ? "" : text;
            return this;
        }

        /** Whether the file flags the track as its default; default false. */
        public Builder defaultTrack(boolean value) {
            isDefault = value;
            return this;
        }

        /** Whether the track holds only forced lines; default false. */
        public Builder forced(boolean value) {
            forced = value;
            return this;
        }

        public PictureSubtitle build() {
            return new PictureSubtitle(this);
        }
    }
}
