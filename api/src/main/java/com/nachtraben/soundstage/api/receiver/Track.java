package com.nachtraben.soundstage.api.receiver;

import java.util.Objects;
import java.util.UUID;

/**
 * A track as an add-on sees it: what a player would read about it, never Soundstage's own objects. Soundstage makes
 * these; an add-on reads them, and makes one only in its own tests.
 *
 * <ul>
 *   <li>{@link #source()} is a stable id for where it comes from: {@code youtube}, {@code soundcloud}, {@code twitch},
 *       {@code media} (the server's media folder), {@code station} (a featured station), {@code share} (a player's
 *       own audio), {@code broadcast}, an add-on library's {@code <addon>:<library>}, an add-on resolver's prefix
 *       without its closing colon ({@code myradio} for {@code myradio:12345}), or {@code web} for any other link.</li>
 *   <li>{@link #link()} is what was queued: a web address, or an add-on's own identifier for a library item (never
 *       the address the add-on resolved it to).</li>
 *   <li>{@link #lengthMillis()} is {@link #UNKNOWN_LENGTH} for a live stream or a file of unknown length.</li>
 *   <li>{@link #addedBy()} is the player who added it, or null when the server, a broadcast or an add-on did, or when
 *       the receiver was saved and loaded again since.</li>
 * </ul>
 */
public final class Track {
    public static final long UNKNOWN_LENGTH = -1;

    private final String title;
    private final String artist;
    private final String source;
    private final String link;
    private final long lengthMillis;
    private final boolean live;
    private final UUID addedBy;

    private Track(Builder b) {
        this.title = b.title;
        this.artist = b.artist;
        this.source = b.source;
        this.link = b.link;
        this.lengthMillis = b.lengthMillis;
        this.live = b.live;
        this.addedBy = b.addedBy;
    }

    public static Builder builder(String title) {
        return new Builder(title);
    }

    public String title() {
        return title;
    }

    /** The artist or uploader, or "" when unknown. */
    public String artist() {
        return artist;
    }

    public String source() {
        return source;
    }

    public String link() {
        return link;
    }

    public long lengthMillis() {
        return lengthMillis;
    }

    public boolean live() {
        return live;
    }

    public UUID addedBy() {
        return addedBy;
    }

    /** Equal when every part is equal. */
    @Override
    public boolean equals(Object o) {
        return o instanceof Track t && lengthMillis == t.lengthMillis && live == t.live && title.equals(t.title)
                && artist.equals(t.artist) && source.equals(t.source) && link.equals(t.link)
                && Objects.equals(addedBy, t.addedBy);
    }

    @Override
    public int hashCode() {
        return Objects.hash(title, artist, source, link, lengthMillis, live, addedBy);
    }

    @Override
    public String toString() {
        return "Track[" + title + " (" + source + ")]";
    }

    /** Defaults: artist "", source {@code web}, link "", length {@link #UNKNOWN_LENGTH}, not live, added by nobody. */
    public static final class Builder {
        private final String title;
        private String artist = "";
        private String source = "web";
        private String link = "";
        private long lengthMillis = UNKNOWN_LENGTH;
        private boolean live;
        private UUID addedBy;

        private Builder(String title) {
            this.title = Objects.requireNonNullElse(title, "");
        }

        public Builder artist(String artist) {
            this.artist = Objects.requireNonNullElse(artist, "");
            return this;
        }

        public Builder source(String source) {
            this.source = Objects.requireNonNullElse(source, "web");
            return this;
        }

        public Builder link(String link) {
            this.link = Objects.requireNonNullElse(link, "");
            return this;
        }

        public Builder lengthMillis(long lengthMillis) {
            this.lengthMillis = lengthMillis < 0 ? UNKNOWN_LENGTH : lengthMillis;
            return this;
        }

        public Builder live(boolean live) {
            this.live = live;
            return this;
        }

        public Builder addedBy(UUID addedBy) {
            this.addedBy = addedBy;
            return this;
        }

        public Track build() {
            return new Track(this);
        }
    }
}
