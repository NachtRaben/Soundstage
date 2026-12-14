package com.nachtraben.soundstage.api;

import java.util.List;
import java.util.Objects;

/**
 * One line an add-on adds to the Server settings page. Its words are literal text, since the player's game may not
 * have the add-on's translations.
 *
 * <p>Immutable and safe to share between threads. Made through its factories or {@link #builder(String, Kind)}; no
 * accessor but {@link #key()}, {@link #kind()} and {@link #value()} returns null.
 */
public final class SettingRow {
    public enum Kind {
        TEXT,
        ADDRESS,
        SWITCH,
        NUMBER,
        CHOICE,
        LIST,
        SECRET,
        BUTTON
    }

    public static final int MAX_KEY = 32;
    public static final int MAX_TITLE = 100;
    public static final int MAX_HELP = 512;
    public static final int MAX_NOTE = 200;
    public static final int MAX_OPTIONS = 64;
    public static final int MAX_LENGTH = 1024;
    public static final int DEFAULT_LENGTH = 256;

    private final String key;
    private final Kind kind;
    private final String title;
    private final String help;
    private final Object value;
    private final String note;
    private final int min;
    private final int max;
    private final List<String> options;
    private final int maxLength;

    private SettingRow(String key, Kind kind, String title, String help, Object value, String note, int min, int max,
                       List<String> options, int maxLength) {
        this.key = key;
        this.kind = kind;
        this.title = title == null ? "" : title;
        this.help = help == null ? "" : help;
        this.value = value;
        this.note = note == null ? "" : note;
        this.min = min;
        this.max = max;
        this.options = options == null ? List.of() : List.copyOf(options);
        this.maxLength = maxLength;
    }

    public static SettingRow text(String key, String title, String help, String value) {
        return new SettingRow(key, Kind.TEXT, title, help, value == null ? "" : value, "", 0, 0, List.of(),
                DEFAULT_LENGTH);
    }

    // An http or https address. An operator types it, so the link filters players are held to don't apply.
    public static SettingRow address(String key, String title, String help, String value) {
        return new SettingRow(key, Kind.ADDRESS, title, help, value == null ? "" : value, "", 0, 0, List.of(),
                DEFAULT_LENGTH);
    }

    public static SettingRow toggle(String key, String title, String help, boolean on) {
        return new SettingRow(key, Kind.SWITCH, title, help, on, "", 0, 0, List.of(), 0);
    }

    public static SettingRow number(String key, String title, String help, int value, int min, int max) {
        return new SettingRow(key, Kind.NUMBER, title, help, value, "", min, max, List.of(), 0);
    }

    public static SettingRow choice(String key, String title, String help, String value, List<String> options) {
        return new SettingRow(key, Kind.CHOICE, title, help, value == null ? "" : value, "", 0, 0, options, 0);
    }

    public static SettingRow list(String key, String title, String help, List<String> values) {
        return new SettingRow(key, Kind.LIST, title, help, values == null ? List.of() : List.copyOf(values), "", 0, 0,
                List.of(), DEFAULT_LENGTH);
    }

    // Typed once, handed to change as its text ("" clears it), and never sent back: players see only whether it is set.
    public static SettingRow secret(String key, String title, String help, boolean isSet) {
        return new SettingRow(key, Kind.SECRET, title, help, isSet, "", 0, 0, List.of(), DEFAULT_LENGTH);
    }

    // A button that asks the add-on to do something; the answer of press is the note the line then shows.
    public static SettingRow button(String key, String title, String help) {
        return new SettingRow(key, Kind.BUTTON, title, help, "", "", 0, 0, List.of(), 0);
    }

    public String key() {
        return key;
    }

    public Kind kind() {
        return kind;
    }

    public String title() {
        return title;
    }

    public String help() {
        return help;
    }

    /** A String for text, an address, a choice and a button; a Boolean for a switch and a secret (whether it is set);
     *  an Integer for a number; a List of String for a list. */
    public Object value() {
        return value;
    }

    public String note() {
        return note;
    }

    public int min() {
        return min;
    }

    public int max() {
        return max;
    }

    public List<String> options() {
        return options;
    }

    public int maxLength() {
        return maxLength;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SettingRow that && min == that.min && max == that.max && maxLength == that.maxLength
                && Objects.equals(key, that.key) && kind == that.kind && title.equals(that.title)
                && help.equals(that.help) && Objects.equals(value, that.value) && note.equals(that.note)
                && options.equals(that.options);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, kind, title, help, value, note, min, max, options, maxLength);
    }

    // A secret's line holds only whether it is set, so the row prints whole.
    @Override
    public String toString() {
        return "SettingRow[" + key + ", " + kind + ", " + title + ", " + value + "]";
    }

    public SettingRow withNote(String text) {
        return toBuilder().note(text).build();
    }

    // The longest text a person may type, up to MAX_LENGTH.
    public SettingRow withMaxLength(int length) {
        return toBuilder().maxLength(length).build();
    }

    public static Builder builder(String key, Kind kind) {
        return new Builder(key, kind);
    }

    public Builder toBuilder() {
        return new Builder(key, kind).title(title).help(help).value(value).note(note).range(min, max).options(options)
                .maxLength(maxLength);
    }

    /** Collects a {@link SettingRow}'s parts; a part not set keeps its default: "", 0 or none. */
    public static final class Builder {
        private final String key;
        private final Kind kind;
        private String title = "";
        private String help = "";
        private Object value = "";
        private String note = "";
        private int min;
        private int max;
        private List<String> options = List.of();
        private int maxLength;

        private Builder(String key, Kind kind) {
            this.key = key;
            this.kind = kind;
        }

        public Builder title(String text) { title = text; return this; }
        public Builder help(String text) { help = text; return this; }
        public Builder value(Object v) { value = v; return this; }
        public Builder note(String text) { note = text; return this; }
        public Builder range(int low, int high) { min = low; max = high; return this; }
        public Builder options(List<String> values) { options = values; return this; }
        public Builder maxLength(int length) { maxLength = length; return this; }

        public SettingRow build() {
            return new SettingRow(key, kind, title, help, value, note, min, max, options, maxLength);
        }
    }
}
