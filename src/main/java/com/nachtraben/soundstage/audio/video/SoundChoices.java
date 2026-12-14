package com.nachtraben.soundstage.audio.video;

import org.jetbrains.annotations.Nullable;

public interface SoundChoices {
    @Nullable String language();

    @Nullable String trackChoice(String identifier);

    void offered();

    // Nothing on the server could read what the track holds, so it plays with sound only.
    default void unread(String identifier) {
    }

    // The server has no decoder for the track's sound, so its picture plays without it.
    default void undecodable(String identifier) {
    }
}
