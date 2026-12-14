package com.nachtraben.soundstage.api;

/**
 * An add-on, found through {@code META-INF/services/com.nachtraben.soundstage.api.SoundstageAddon} in its jar. An
 * add-on implements it; methods added within 1.x are default methods. An exception from any call is caught and logged,
 * and counts as no answer; it never stops playback or a screen.
 */
public interface SoundstageAddon {
    /**
     * The add-on's id: 1 to 32 of {@code a-z}, {@code 0-9} and {@code _}, unique among add-ons. It names the add-on's
     * libraries ({@code <id>:<library>}), visualizers, settings and world folder. An add-on with a malformed id, or an
     * id another add-on already has, is not loaded.
     */
    String id();

    /**
     * The oldest {@link SoundstageApi#VERSION} this add-on works with, as {@code major.minor.patch} (such as
     * {@code "1.1.0"}); null or blank for any. A Soundstage whose API is older, or of another major version, does not
     * load the add-on and says so in one log line.
     */
    String minimumApi();

    /**
     * Registers the add-on's parts, at game start, once for each side. {@link Side#SERVER} is called on every game that
     * may host a server, a player's game included, before any world opens; {@link Side#CLIENT} only on a player's
     * game. Work that writes files or starts threads should wait for a server to start
     * ({@code ReceiverListener.serverStarted}), so a player who never hosts a world is spared it.
     */
    void register(Registrar registrar, Side side);

    /**
     * Reads the add-on's settings again for {@code /soundstage reload}, on Soundstage's add-on threads with a 10 second
     * timeout.
     *
     * @return one line for the operator who asked, shown as written; "" for a plain "reloaded"
     */
    default String reload() {
        return "";
    }
}
