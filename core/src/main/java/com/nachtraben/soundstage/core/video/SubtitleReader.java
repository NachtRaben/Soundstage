package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.ContainerReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

// A subtitle track, text or pictures, read from its file alongside the film: from a little behind where it plays to a
// minute ahead, again from wherever it jumps to. Only that window is kept, and handed on as it changes.
public final class SubtitleReader {

    public interface Opener {
        ByteSource open() throws IOException;
    }

    static final long AHEAD_NANOS = 60_000_000_000L;
    static final long BEHIND_NANOS = 10_000_000_000L;
    // A jump this far past what has been read opens the file again at the new place, as a seek does.
    static final long JUMP_NANOS = 30_000_000_000L;
    static final long PUBLISH_NANOS = 1_000_000_000L;
    // One turn's work: a file of countless tiny samples or huge pictures still yields the thread between turns.
    static final int SAMPLES_PER_TURN = 512;
    static final long PIXELS_PER_TURN = 8_000_000;
    // Every track's sample table grows with the film; past this growth, and at most this often, the file opens again
    // where the film plays.
    static final long TABLE_BYTES = 4L * 1024 * 1024;
    static final long REOPEN_NANOS = 120_000_000_000L;
    // The record of each cue read, so one read again after a jump is not kept twice.
    static final int SEEN_BYTES = 64;
    static final String TOO_MANY = "more cues close together than this mod keeps at once; later ones wait";
    static final String UNREADABLE = "a cue this mod could not read";
    // A run of unreadable samples this long ends the track: its file is not what its index says.
    static final int FAILED_RUN = 32;
    private static final long WAIT_MILLIS = 250;

    private final SubtitleBlocks blocks;
    private final DecodeProblems problems;
    private final List<SubtitleCue> cues = new ArrayList<>();
    private final Set<Long> seen = new HashSet<>();
    private boolean opened;
    private CueDecoder decoder;
    private long fromNanos;
    // The earliest place whose cues are all still held: where the file opened, or what the window has let go since.
    private long coveredNanos;
    private long tablesAtOpen;
    private int next;
    private int refused;
    private long held;
    private boolean changed;
    private boolean publishedSinceOpen;
    private int failedRun;

    public SubtitleReader(Opener opener, int trackIndex, ContainerReader others) {
        this(opener, trackIndex, others, null);
    }

    // problem hears each reason a sample was dropped, once.
    public SubtitleReader(Opener opener, int trackIndex, ContainerReader others, Consumer<String> problem) {
        this(new DemuxedBlocks(opener, trackIndex, others), problem);
    }

    public SubtitleReader(SubtitleBlocks blocks, Consumer<String> problem) {
        this.blocks = blocks;
        this.problems = new DecodeProblems(problem);
    }

    // Returns when no longer wanted; positionMillis is where the film plays now.
    public void run(LongSupplier positionMillis, BooleanSupplier wanted, CueSink publish)
            throws IOException, InterruptedException {
        long published = System.nanoTime() - PUBLISH_NANOS;
        // A reader held back for room reads nothing, so the film passing it is no reason to open the file again.
        boolean roomless = false;
        try {
            while (wanted.getAsBoolean()) {
                long position = Math.max(0, positionMillis.getAsLong()) * 1_000_000L;
                if (!opened || position < coveredNanos
                        || !roomless && position - JUMP_NANOS > Math.max(reached(), fromNanos)
                        || position - fromNanos > REOPEN_NANOS && blocks.tableBytes() - tablesAtOpen > TABLE_BYTES) {
                    open(position);
                }
                prune(position / 1_000_000);
                // Indexing further grows the tables and the blocks, so it waits for room as reading does.
                roomless = !publish.room(held, blocks.heldBytes());
                if (!roomless) {
                    blocks.playing(position, position + AHEAD_NANOS);
                    read(position, wanted, publish);
                }
                if (decoder.refused()) throw new IOException("its subtitle pictures are damaged");
                long now = System.nanoTime();
                if (changed && (now - published >= PUBLISH_NANOS || !publishedSinceOpen)) {
                    published = now;
                    changed = false;
                    publishedSinceOpen = true;
                    publish.accept(new CueTrack(sorted()));
                }
                Thread.sleep(WAIT_MILLIS);
            }
        } finally {
            blocks.close();
            opened = false;
        }
    }

    // Reads the samples indexed since the last call, from a little before where the film was when the file opened,
    // until the window's bytes are spent or the turn's work is done.
    int read(long positionNanos, BooleanSupplier wanted, CueSink room) throws IOException {
        int n = blocks.count();
        long pixelsAtStart = decoder.pixels();
        long readerBytes = blocks.heldBytes();
        for (int turn = 0; next < n; next++, turn++) {
            if (cues.size() >= CueParser.MAX_CUES) {
                problems.count(TOO_MANY);
                break;
            }
            if (turn >= SAMPLES_PER_TURN || decoder.pixels() - pixelsAtStart >= PIXELS_PER_TURN) break;
            if (!wanted.getAsBoolean() || !room.room(held, readerBytes) || decoder.refused()) break;
            long start = blocks.startNanos(next);
            if (start > positionNanos + AHEAD_NANOS) break;
            long length = blocks.durationNanos(next);
            if (length == 0 && next == n - 1) {
                if (!blocks.complete()) break;
                length = Math.max(0, blocks.endNanos() - start);
            }
            if (start + length < Math.max(fromNanos, positionNanos - BEHIND_NANOS)) continue;
            SubtitleCue cue;
            try {
                byte[] sample = blocks.sample(next, decoder.maxSampleBytes());
                if (sample == null) {
                    refused++;
                    problems.count("a sample larger than this mod reads");
                    continue;
                }
                cue = decoder.decode(sample, start / 1_000_000, (start + length) / 1_000_000);
            } catch (RuntimeException e) {
                problems.count(UNREADABLE);
                if (++failedRun >= FAILED_RUN) {
                    throw new IOException("its last " + FAILED_RUN + " cues could not be read");
                }
                continue;
            }
            failedRun = 0;
            if (cue != null && seen.add(cue.key())) {
                cues.add(cue);
                held += bytesHeld(cue);
                changed = true;
            }
        }
        return cues.size();
    }

    // Keeps the window: cues ended long ago go, and so do cues far ahead, left from before a jump back.
    void prune(long positionMillis) {
        long behind = positionMillis - BEHIND_NANOS / 1_000_000;
        coveredNanos = Math.max(coveredNanos, behind * 1_000_000);
        long ahead = positionMillis + 2 * AHEAD_NANOS / 1_000_000;
        Iterator<SubtitleCue> it = cues.iterator();
        while (it.hasNext()) {
            SubtitleCue cue = it.next();
            if (cue.endMs() >= behind && cue.startMs() <= ahead) continue;
            it.remove();
            seen.remove(cue.key());
            held -= bytesHeld(cue);
            changed = true;
        }
    }

    // How far reading has come: the next sample's start in a source indexed whole, else how far it is indexed. A jump
    // well past it opens the source at the new place, which a whole index finds by its table.
    private long reached() {
        if (!blocks.complete()) return blocks.indexedNanos();
        return next < blocks.count() ? blocks.startNanos(next) : Long.MAX_VALUE;
    }

    void open(long positionNanos) throws IOException {
        opened = false;
        publishedSinceOpen = false;
        fromNanos = Math.max(0, positionNanos - BEHIND_NANOS);
        coveredNanos = fromNanos;
        blocks.seek(fromNanos);
        // The engine names a track stored in a way it cannot undo, such as encrypted or compressed with bzlib.
        if (!blocks.track().playable()) {
            throw new IOException("its subtitle track cannot be read: " + blocks.track().unplayable);
        }
        if (decoder == null) decoder = SubtitleSamples.decoder(blocks.track(), blocks.tracks(), problems);
        if (decoder == null) throw new IOException("its subtitle track is not one this mod reads");
        decoder.reset();
        tablesAtOpen = blocks.tableBytes();
        next = blocks.first();
        opened = true;
    }

    private static long bytesHeld(SubtitleCue cue) {
        return SubtitleBudget.bytesOf(cue) + SEEN_BYTES;
    }

    int refused() {
        return refused;
    }

    long held() {
        return held;
    }

    DecodeProblems problems() {
        return problems;
    }

    List<SubtitleCue> sorted() {
        List<SubtitleCue> copy = new ArrayList<>(cues);
        copy.sort(Comparator.comparingLong(SubtitleCue::startMs));
        return copy;
    }
}
