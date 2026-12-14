package com.nachtraben.soundstage.core.video;

import java.util.function.Consumer;

// Where a subtitle extraction hands its cues; a reader that follows its film asks first whether it may hold more.
public interface CueSink extends Consumer<CueTrack> {

    // What a reader holds now: its cues, and its file blocks and sample tables. True while it may read on.
    default boolean room(long cueBytes, long readerBytes) {
        return true;
    }

    // The extraction is ending early on an error that may pass, so a viewer still wanting it may start it again.
    default void endedEarly() {
    }
}
