package com.nachtraben.soundstage.api;

/**
 * The add-on API's version, and the rules by which the API grows without breaking an add-on built against an older
 * one.
 *
 * <ul>
 *   <li>Nothing is removed and nothing changes its meaning within a major version. A member to retire is deprecated
 *       and stays until the next major version.</li>
 *   <li>A type an add-on makes that has optional parts ({@link Entry}, {@link Resolved}, {@link AudioOption},
 *       {@link ExternalSubtitle}, {@link PictureSubtitle}, {@link SettingRow}) is a final class with no public
 *       constructor, made through its builder or factories. A part added later is a new builder setter with a stated
 *       default, so an add-on that never sets it still links and behaves as before.</li>
 *   <li>A small value an add-on makes whose parts are all required ({@link Page}, {@link ShapedStream},
 *       {@link LibraryStatus}, {@link CardDecor}, {@link RequestBody}) is a record; one that gains a part keeps its
 *       old constructor beside the new one.</li>
 *   <li>An interface an add-on implements gains only default methods.</li>
 *   <li>A type whose documentation says Soundstage implements it may gain methods of any kind: an add-on calls it and
 *       never implements it, not even in its tests. A type whose documentation says Soundstage makes it may gain
 *       parts, keeping its old constructor; an add-on reads it and makes one only in its own tests.</li>
 *   <li>An enum may gain constants: treat one you do not know as each enum's documentation says.</li>
 *   <li>Each release that adds to the API raises the minor number of {@link #VERSION}, and the members it adds say
 *       {@code @since} that version. An add-on that uses an addition names that version in
 *       {@link SoundstageAddon#minimumApi()}, so an older Soundstage refuses it with one log line rather than failing
 *       at a call.</li>
 * </ul>
 */
public final class SoundstageApi {
    /** The running Soundstage's API version, {@code major.minor.patch}; read when the add-on runs, never copied in. */
    public static final String VERSION = ApiVersion.value();

    private SoundstageApi() {}

    /**
     * Whether the running API is of the same major version as {@code minimum} and no older; true for null or blank.
     * False for a version that is not one to three dot-separated numbers.
     */
    public static boolean satisfies(String minimum) {
        if (minimum == null || minimum.isBlank()) return true;
        int[] have = parse(VERSION);
        int[] need = parse(minimum.strip());
        if (have == null || need == null) return false;
        if (have[0] != need[0]) return false;
        if (have[1] != need[1]) return have[1] > need[1];
        return have[2] >= need[2];
    }

    private static int[] parse(String version) {
        String[] parts = version.split("\\.");
        if (parts.length < 1 || parts.length > 3) return null;
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            return major < 0 || minor < 0 || patch < 0 ? null : new int[]{major, minor, patch};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
