package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.SurroundTap;
import com.nachtraben.soundstage.core.video.RunListener;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;

import java.io.Closeable;
import java.io.IOException;
import java.util.function.LongSupplier;

// One run of a track's sound and picture, as the media module reads them here.
interface CopyRun {

    // A run being played: its sound into LavaPlayer, its timings and pictures to the listener.
    interface Playing extends AutoCloseable {
        // Returns when the run's sound has ended; throws when it was cut short.
        void provide() throws Exception;

        // After an end of its own: hands on what the run still holds.
        void flush();

        @Override
        void close() throws Exception;
    }

    // Where a run asked to start at askedMillis starts on the track's timeline: a live stream's at its live start.
    default long startsAt(long askedMillis) {
        return askedMillis;
    }

    // tap is where the run's own 5.1 goes, or null when no receiver wants it or the sound has none.
    Playing play(RunListener listener, AudioProcessingContext context, long startMillis, String describes,
                 LongSupplier madeMillis, SurroundTap tap) throws IOException;

    void abandon();

    boolean isAbandoned();

    // Closed when the run ends, however it ends: the relays it reads from.
    CopyRun owning(Closeable closeable);

    void close();
}
