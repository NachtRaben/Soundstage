package com.nachtraben.soundstage.core.video;

// Turns one subtitle track's samples into cues in the order they play; a picture track keeps state between samples.
public interface CueDecoder {

    int maxSampleBytes();

    // Null when the sample shows nothing new.
    SubtitleCue decode(byte[] data, long startMs, long endMs);

    // A reopen or a jump back: nothing decoded before carries over.
    void reset();

    // Pixels expanded or scanned so far, which is what a picture costs to decode.
    long pixels();

    // Bytes of the arrays it has allocated so far.
    long allocated();

    // The track is damaged: its first samples all failed.
    boolean refused();
}
