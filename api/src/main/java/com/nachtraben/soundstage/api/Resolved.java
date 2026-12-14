package com.nachtraben.soundstage.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What an identifier resolves to: the address Soundstage plays, and what it shows and offers beside it.
 *
 * <p>Immutable and safe to share between threads. Made through {@link #builder(String)}; no accessor but
 * {@link #url()} returns null.
 */
public final class Resolved {
    private final String url;
    private final Map<String, String> headers;
    private final String title;
    private final String author;
    private final String artworkUrl;
    private final long durationMillis;
    private final List<ExternalSubtitle> subtitles;
    private final boolean ownerConfigured;
    private final Optional<ShapedSource> shaped;
    private final List<PictureSubtitle> pictureSubtitles;
    private final List<AudioOption> audioTracks;
    private final RequestBody body;

    private Resolved(Builder builder) {
        url = builder.url;
        headers = builder.headers;
        title = builder.title;
        author = builder.author;
        artworkUrl = builder.artworkUrl;
        durationMillis = builder.durationMillis;
        subtitles = builder.subtitles;
        ownerConfigured = builder.ownerConfigured;
        shaped = builder.shaped;
        pictureSubtitles = builder.pictureSubtitles;
        audioTracks = builder.audioTracks;
        body = builder.body;
    }

    /** @param url the http or https address to play */
    public static Builder builder(String url) {
        return new Builder(url);
    }

    public String url() {
        return url;
    }

    /** Headers sent with every fetch of the address, to its own host only; empty when none. */
    public Map<String, String> headers() {
        return headers;
    }

    /** "" when the item's own metadata should name it. */
    public String title() {
        return title;
    }

    /** "" when none. */
    public String author() {
        return author;
    }

    /** An http or https address; "" when none. */
    public String artworkUrl() {
        return artworkUrl;
    }

    /** In milliseconds, or {@link Entry#UNKNOWN_DURATION}. */
    public long durationMillis() {
        return durationMillis;
    }

    public List<ExternalSubtitle> subtitles() {
        return subtitles;
    }

    /** Whether whoever runs the server set this source up, so it may reach that server's own network. */
    public boolean ownerConfigured() {
        return ownerConfigured;
    }

    public Optional<ShapedSource> shaped() {
        return shaped;
    }

    /** Read from the item's own file; offered only for a source set up by whoever runs the server. */
    public List<PictureSubtitle> pictureSubtitles() {
        return pictureSubtitles;
    }

    public List<AudioOption> audioTracks() {
        return audioTracks;
    }

    /** {@link RequestBody#NONE} unless the address is fetched with POST. */
    public RequestBody body() {
        return body;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Resolved that && durationMillis == that.durationMillis
                && ownerConfigured == that.ownerConfigured && Objects.equals(url, that.url)
                && headers.equals(that.headers) && title.equals(that.title) && author.equals(that.author)
                && artworkUrl.equals(that.artworkUrl) && subtitles.equals(that.subtitles)
                && shaped.equals(that.shaped) && pictureSubtitles.equals(that.pictureSubtitles)
                && audioTracks.equals(that.audioTracks) && body.equals(that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(url, headers, title, author, artworkUrl, durationMillis, subtitles, ownerConfigured,
                shaped, pictureSubtitles, audioTracks, body);
    }

    // The headers may carry a sign-in, so only their names reach a log line.
    @Override
    public String toString() {
        return "Resolved[" + url + ", headers " + headers.keySet() + ", " + title + "]";
    }

    /** Collects a {@link Resolved}'s parts; a part not set keeps the default its setter names. */
    public static final class Builder {
        private final String url;
        private Map<String, String> headers = Map.of();
        private String title = "";
        private String author = "";
        private String artworkUrl = "";
        private long durationMillis = Entry.UNKNOWN_DURATION;
        private List<ExternalSubtitle> subtitles = List.of();
        private boolean ownerConfigured;
        private Optional<ShapedSource> shaped = Optional.empty();
        private List<PictureSubtitle> pictureSubtitles = List.of();
        private List<AudioOption> audioTracks = List.of();
        private RequestBody body = RequestBody.NONE;

        private Builder(String url) {
            this.url = url;
        }

        /** Default none. Null reads as none; the map is copied. */
        public Builder headers(Map<String, String> value) {
            headers = value == null ? Map.of() : Map.copyOf(value);
            return this;
        }

        /** Default "". Null reads as "". */
        public Builder title(String value) {
            title = value == null ? "" : value;
            return this;
        }

        /** Default "". Null reads as "". */
        public Builder author(String value) {
            author = value == null ? "" : value;
            return this;
        }

        /** Default "". Null reads as "". */
        public Builder artwork(String url) {
            artworkUrl = url == null ? "" : url;
            return this;
        }

        /** In milliseconds; default {@link Entry#UNKNOWN_DURATION}. */
        public Builder duration(long millis) {
            durationMillis = millis;
            return this;
        }

        /** Default none. Null reads as none; the list is copied. */
        public Builder subtitles(List<ExternalSubtitle> value) {
            subtitles = value == null ? List.of() : List.copyOf(value);
            return this;
        }

        /** Set up by whoever runs the server, so it may reach that server's own network; default false. */
        public Builder ownerConfigured(boolean value) {
            ownerConfigured = value;
            return this;
        }

        /** Default none. Null reads as none. */
        public Builder shaped(ShapedSource source) {
            shaped = Optional.ofNullable(source);
            return this;
        }

        /** Default none. Null reads as none; the list is copied. */
        public Builder pictureSubtitles(List<PictureSubtitle> value) {
            pictureSubtitles = value == null ? List.of() : List.copyOf(value);
            return this;
        }

        /** Default none. Null reads as none; the list is copied. */
        public Builder audioTracks(List<AudioOption> value) {
            audioTracks = value == null ? List.of() : List.copyOf(value);
            return this;
        }

        /** Sent to the address's own host and port only, with the headers; default {@link RequestBody#NONE}. */
        public Builder body(RequestBody value) {
            body = value == null ? RequestBody.NONE : value;
            return this;
        }

        public Resolved build() {
            return new Resolved(this);
        }
    }
}
