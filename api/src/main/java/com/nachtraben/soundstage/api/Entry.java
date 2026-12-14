package com.nachtraben.soundstage.api;

import java.util.Objects;

/**
 * One row of a library page: a folder to open or an item to play.
 *
 * <p>Immutable and safe to share between threads. Made through {@link #builder(String, Kind, String)}; the
 * accessors other than {@link #id()}, {@link #kind()} and {@link #title()} never return null.
 */
public final class Entry {
    public static final int MAX_ID = 256;
    public static final int MAX_TITLE = 200;
    public static final int MAX_DESCRIPTION = 1000;
    public static final long UNKNOWN_DURATION = -1L;

    private final String id;
    private final Kind kind;
    private final String title;
    private final String subtitle;
    private final String artworkUrl;
    private final long durationMillis;
    private final String description;
    private final boolean live;

    private Entry(Builder builder) {
        id = builder.id;
        kind = builder.kind;
        title = builder.title;
        subtitle = builder.subtitle;
        artworkUrl = builder.artworkUrl;
        durationMillis = builder.durationMillis;
        description = builder.description;
        live = builder.live;
    }

    /**
     * @param id    the row's id within its library, at most {@link #MAX_ID} characters; Soundstage leaves out a row
     *              with none, or with a longer one
     * @param kind  a folder or an item; Soundstage leaves out a row with none
     * @param title the row's name, clipped to {@link #MAX_TITLE} characters
     */
    public static Builder builder(String id, Kind kind, String title) {
        return new Builder(id, kind, title);
    }

    public String id() {
        return id;
    }

    public Kind kind() {
        return kind;
    }

    public String title() {
        return title;
    }

    /** The line under the title, such as an artist; "" when none. */
    public String subtitle() {
        return subtitle;
    }

    /** The row's picture, an http or https address; "" when none. */
    public String artworkUrl() {
        return artworkUrl;
    }

    /** The item's length in milliseconds, or {@link #UNKNOWN_DURATION}. */
    public long durationMillis() {
        return durationMillis;
    }

    /** Longer text about the row, clipped to {@link #MAX_DESCRIPTION} characters; "" when none. */
    public String description() {
        return description;
    }

    /** Whether the item is a live stream, with no end. */
    public boolean live() {
        return live;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Entry that && durationMillis == that.durationMillis && live == that.live
                && Objects.equals(id, that.id) && kind == that.kind && Objects.equals(title, that.title)
                && subtitle.equals(that.subtitle) && artworkUrl.equals(that.artworkUrl)
                && description.equals(that.description);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, kind, title, subtitle, artworkUrl, durationMillis, description, live);
    }

    @Override
    public String toString() {
        return "Entry[" + id + ", " + kind + ", " + title + "]";
    }

    /** Collects an {@link Entry}'s parts; a part not set keeps the default its setter names. */
    public static final class Builder {
        private final String id;
        private final Kind kind;
        private final String title;
        private String subtitle = "";
        private String artworkUrl = "";
        private long durationMillis = UNKNOWN_DURATION;
        private String description = "";
        private boolean live;

        private Builder(String id, Kind kind, String title) {
            this.id = id;
            this.kind = kind;
            this.title = title;
        }

        /** Default "". Null reads as "". */
        public Builder subtitle(String value) {
            subtitle = value == null ? "" : value;
            return this;
        }

        /** Default "". Null reads as "". */
        public Builder artwork(String url) {
            artworkUrl = url == null ? "" : url;
            return this;
        }

        /** In milliseconds; default {@link #UNKNOWN_DURATION}. */
        public Builder duration(long millis) {
            durationMillis = millis;
            return this;
        }

        /** Default "". Null reads as "". */
        public Builder description(String value) {
            description = value == null ? "" : value;
            return this;
        }

        /** Default false. */
        public Builder live(boolean value) {
            live = value;
            return this;
        }

        public Entry build() {
            return new Entry(this);
        }
    }
}
