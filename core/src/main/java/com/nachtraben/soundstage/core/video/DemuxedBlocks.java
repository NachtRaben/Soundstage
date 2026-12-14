package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.ContainerReader;
import dev.armadeus.armaweave.media.container.Demuxer;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

// A subtitle track of a file the engine demuxes whole: a seek opens the file again at the new place.
final class DemuxedBlocks implements SubtitleBlocks {

    // The engine keeps up to this much of the file in blocks for each open file.
    static final long BLOCK_BYTES = 16L * 1024 * 1024;

    private final SubtitleReader.Opener opener;
    private final int trackIndex;
    private final Demuxing demuxing;
    private final AtomicLong clock = new AtomicLong();
    private Counted source;
    private Demuxer demuxer;
    private MediaTrack track;

    interface Demuxing {
        Demuxer open(ByteSource source, LongSupplier clock) throws IOException;
    }

    DemuxedBlocks(SubtitleReader.Opener opener, int trackIndex, ContainerReader others) {
        this(opener, trackIndex, (Demuxing) (source, clock) -> ModuleFeed.demux(source, clock, others));
    }

    DemuxedBlocks(SubtitleReader.Opener opener, int trackIndex, Demuxing demuxing) {
        this.opener = opener;
        this.trackIndex = trackIndex;
        this.demuxing = demuxing;
    }

    @Override
    public void seek(long fromNanos) throws IOException {
        close();
        clock.set(fromNanos);
        source = new Counted(opener.open());
        demuxer = demuxing.open(source, clock::get);
        List<MediaTrack> tracks = demuxer.tracks();
        track = trackIndex >= 0 && trackIndex < tracks.size() ? tracks.get(trackIndex) : null;
        if (track == null) throw new IOException("track " + trackIndex + " is not one this mod reads");
        // Only the subtitle track is taken; a reader keeps nothing for a text track until it is chosen.
        demuxer.choose(Codec.Kind.VIDEO, null, fromNanos);
        demuxer.choose(Codec.Kind.AUDIO, null, fromNanos);
        demuxer.choose(track.kind(), track, fromNanos);
        demuxer.seek(fromNanos);
    }

    @Override
    public int first() {
        return 0;
    }

    @Override
    public MediaTrack track() {
        return track;
    }

    @Override
    public List<MediaTrack> tracks() {
        return demuxer == null ? List.of() : demuxer.tracks();
    }

    @Override
    public int count() {
        return track.count;
    }

    @Override
    public long startNanos(int i) {
        return track.ptsNanos(i);
    }

    @Override
    public long durationNanos(int i) {
        return track.durationNanos(i);
    }

    @Override
    public long endNanos() {
        return track.durationNanos();
    }

    // Taken as pictures and sound are, so a reader holding samples lets them go; one over the limit is never read, and
    // goes with the next row taken.
    @Override
    public byte[] sample(int i, int maxBytes) {
        return track.sizeAt(i) > maxBytes ? null : demuxer.chunk(track, i).data();
    }

    @Override
    public boolean complete() {
        return demuxer.complete();
    }

    @Override
    public long indexedNanos() {
        return demuxer.indexedNanos();
    }

    @Override
    public void playing(long positionNanos, long wantNanos) {
        clock.set(positionNanos);
        demuxer.want(wantNanos);
    }

    @Override
    public long heldBytes() {
        return source == null ? 0 : Math.min(BLOCK_BYTES, source.read.get()) + tableBytes();
    }

    @Override
    public long tableBytes() {
        if (demuxer == null) return 0;
        long bytes = 0;
        for (MediaTrack t : demuxer.tracks()) bytes += t.tableBytes();
        return bytes;
    }

    @Override
    public void close() {
        if (demuxer != null) demuxer.close();
        if (source != null) source.close();
        demuxer = null;
        source = null;
        track = null;
    }

    // The file as the engine reads it, counting what it fetched: the engine's blocks are never more than that.
    private static final class Counted implements ByteSource {
        private final ByteSource source;
        final AtomicLong read = new AtomicLong();

        Counted(ByteSource source) {
            this.source = source;
        }

        @Override
        public long length() {
            return source.length();
        }

        @Override
        public byte[] read(long offset, int len) {
            byte[] bytes = source.read(offset, len);
            read.addAndGet(bytes.length);
            return bytes;
        }

        @Override
        public long fetchedEnd(long offset) {
            return source.fetchedEnd(offset);
        }

        @Override
        public long fetchedBytes() {
            return source.fetchedBytes();
        }

        @Override
        public void close() {
            source.close();
        }
    }
}
