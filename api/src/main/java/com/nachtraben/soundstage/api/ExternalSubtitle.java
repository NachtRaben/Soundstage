package com.nachtraben.soundstage.api;

import java.util.Map;
import java.util.Objects;

/**
 * A subtitle file beside the item, which the server fetches. Soundstage names the track for each player in that
 * player's own language from these facts.
 *
 * <p>Immutable and safe to share between threads. Made through {@link #builder(String)}; no accessor returns null.
 */
public final class ExternalSubtitle {
    private final String url;
    private final Map<String, String> headers;
    private final String language;
    private final String title;
    private final boolean isDefault;
    private final boolean forced;

    private ExternalSubtitle(Builder builder) {
        url = builder.url;
        headers = builder.headers;
        language = builder.language;
        title = builder.title;
        isDefault = builder.isDefault;
        forced = builder.forced;
    }

    /** @param url the file's http or https address, in WebVTT or SubRip; Soundstage leaves out any other */
    public static Builder builder(String url) {
        return new Builder(url);
    }

    /** The file's address, as given. */
    public String url() {
        return url;
    }

    /** Headers sent with the fetch, to the address's own host only; empty when none. */
    public Map<String, String> headers() {
        return headers;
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
        return other instanceof ExternalSubtitle that && isDefault == that.isDefault && forced == that.forced
                && Objects.equals(url, that.url) && headers.equals(that.headers) && language.equals(that.language)
                && title.equals(that.title);
    }

    @Override
    public int hashCode() {
        return Objects.hash(url, headers, language, title, isDefault, forced);
    }

    // The headers may carry a sign-in, so only their names reach a log line.
    @Override
    public String toString() {
        return "ExternalSubtitle[" + url + ", headers " + headers.keySet() + ", " + language + ", " + title
                + (isDefault ? ", default" : "") + (forced ? ", forced]" : "]");
    }

    /** Collects an {@link ExternalSubtitle}'s parts; a part not set keeps the default its setter names. */
    public static final class Builder {
        private final String url;
        private Map<String, String> headers = Map.of();
        private String language = "";
        private String title = "";
        private boolean isDefault;
        private boolean forced;

        private Builder(String url) {
            this.url = url;
        }

        /** Headers for the fetch; default none. Null reads as none; the map is copied. */
        public Builder headers(Map<String, String> value) {
            headers = value == null ? Map.of() : Map.copyOf(value);
            return this;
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

        public ExternalSubtitle build() {
            return new ExternalSubtitle(this);
        }
    }
}
