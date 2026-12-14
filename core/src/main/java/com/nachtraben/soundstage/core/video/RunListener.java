package com.nachtraben.soundstage.core.video;

// What a run hands on as it plays: each picture unit, and how much sound has been read.
public interface RunListener {
    void onVideo(VideoAccessUnit unit);

    // The sound from pts90k on, where this many coded frames (container samples, not PCM samples) begin.
    void onAudio(long pts90k, int frames);

    // How much later than its own time the decoder now in use hands out the sound read from here on.
    default void onSoundDelay(long millis) {
    }
}
