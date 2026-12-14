package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.video.CueSink;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;

public interface SubtitleSource {

    List<SubtitleChoice.Option> options();

    @Nullable String autoKey(@Nullable String playerLanguage);

    // Runs on the caller's thread until the cues are all read or no longer wanted.
    void extract(String key, CueSink deliver, BooleanSupplier wanted);

    // True when an extraction of this key started from an earlier source of the same track reads what this source
    // would, so it goes on when this source replaces that one.
    default boolean lasts(String key) {
        return false;
    }
}
