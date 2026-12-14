package com.nachtraben.soundstage.api;

/** Which half of the game {@link SoundstageAddon#register} is called for. */
public enum Side {
    /** The server's half: on a dedicated server, and on a player's game, which may host a world. */
    SERVER,
    /** The player's own game: screens, displays and their visualizers. */
    CLIENT
}
