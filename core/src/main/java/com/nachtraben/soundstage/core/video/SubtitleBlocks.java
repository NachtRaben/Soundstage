package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.IOException;
import java.util.List;

// One subtitle track's samples in time order, for SubtitleReader: from a whole file the engine demuxes, or from a far
// file's Cues block by block. The reader keeps the window, the budgets and the cues; a source only finds samples.
public interface SubtitleBlocks extends AutoCloseable {

    // Places the track at fromNanos, opening what it reads from if it must; first() is where reading starts then.
    void seek(long fromNanos) throws IOException;

    int first();

    MediaTrack track();

    List<MediaTrack> tracks();

    int count();

    long startNanos(int i);

    // Zero when unknown.
    long durationNanos(int i);

    // The track's own end, for a last sample that names no duration; zero when unknown.
    long endNanos();

    // Null when the sample is larger than maxBytes; an IllegalArgumentException when it is damaged.
    byte[] sample(int i, int maxBytes) throws IOException;

    boolean complete();

    long indexedNanos();

    // Where the film plays and how far ahead the reader wants samples.
    void playing(long positionNanos, long wantNanos);

    // What the source holds beside the cues: its blocks of the file and its sample tables.
    long heldBytes();

    long tableBytes();

    @Override
    void close();
}
