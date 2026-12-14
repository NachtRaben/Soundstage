package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.BufferedSource;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.CuePoint;
import dev.armadeus.armaweave.media.container.MediaTrack;
import dev.armadeus.armaweave.media.container.WebmDemuxer;
import java.io.IOException;
import java.util.List;

// A far Matroska file's header and Cues, read once a play for its subtitle readers and counted until the play ends. A
// refused file stays refused for the play; a fetch that failed is tried again by the next reader.
public final class CuedFile {

    // The engine walks the header and the Cues through reads of this size; most headers fit in the first.
    static final int INDEX_READ_BYTES = 64 * 1024;
    public static final int MAX_HEADER_BYTES = 1024 * 1024;
    public static final int CUES_BYTES = 4 * 1024 * 1024;
    // One cue point held: its record and its place in the list.
    static final long POINT_BYTES = 64;

    // The file's tracks, where its segment's body starts, its length, the segment's duration (zero when unstated) and
    // its cue points.
    public record Index(List<MediaTrack> tracks, long segmentBody, long length, long durationNanos,
                        List<CuePoint> cues) {
        long heldBytes() {
            return cues.size() * POINT_BYTES;
        }
    }

    private final SubtitleBudget budget;
    private Index index;
    private IOException refused;
    private boolean closed;

    public CuedFile(SubtitleBudget budget) {
        this.budget = budget;
    }

    public synchronized Index index(RangedSource file) throws IOException {
        if (index != null) return index;
        if (closed) throw new IOException("its play has ended");
        if (refused != null) throw refused;
        try {
            index = read(file);
            budget.add(index.heldBytes());
            return index;
        } catch (IOException e) {
            if (file.failure() == null) refused = e;
            throw e;
        }
    }

    // The play's end: the Cues go and their bytes are given back.
    public synchronized void close() {
        closed = true;
        if (index != null) budget.add(-index.heldBytes());
        index = null;
    }

    private static Index read(RangedSource file) throws IOException {
        Capped capped = new Capped(file, MAX_HEADER_BYTES);
        ByteSource source = BufferedSource.of(capped, INDEX_READ_BYTES, MAX_HEADER_BYTES + CUES_BYTES);
        WebmDemuxer demuxer = step(() -> WebmDemuxer.open(source, () -> 0, false), file, capped,
                "its header is larger than " + MAX_HEADER_BYTES + " bytes");
        if (demuxer.timestampScaleNanos() > MatroskaCues.MAX_SCALE) {
            throw new IOException("its time unit is not a film's");
        }
        capped.allow(CUES_BYTES);
        List<CuePoint> cues = step(demuxer::cuePoints, file, capped,
                "its Cues are larger than " + CUES_BYTES + " bytes");
        long length = file.knownLength();
        if (length < 0) throw new IOException("its host does not say how large the file is");
        return new Index(demuxer.tracks(), demuxer.segmentOffset(), length, Math.max(0, demuxer.durationNanos()), cues);
    }

    private interface Step<T> {
        T run() throws IOException;
    }

    // An engine step: a failed fetch ends the load as itself, so the next reader tries again; reads past the limit
    // refuse the file.
    private static <T> T step(Step<T> step, RangedSource file, Capped capped, String over) throws IOException {
        T result;
        try {
            result = step.run();
        } catch (IOException | RuntimeException e) {
            if (file.failure() != null) throw file.failure();
            if (capped.over) throw new IOException(over);
            throw e instanceof IOException io ? io : new IOException("its index could not be read: " + e);
        }
        if (file.failure() != null) throw file.failure();
        if (capped.over) throw new IOException(over);
        return result;
    }

    // The file's bytes up to a limit set again for each part of the index; a read past it gets nothing. Closing it
    // leaves the file open for the readers.
    private static final class Capped implements ByteSource {
        private final RangedSource file;
        private long limit;
        private long taken;
        private boolean over;

        Capped(RangedSource file, long limit) {
            this.file = file;
            this.limit = limit;
        }

        void allow(long more) {
            limit = taken + more;
        }

        @Override
        public long length() {
            return file.length();
        }

        @Override
        public byte[] read(long offset, int len) {
            if (len > limit - taken) {
                over = true;
                return new byte[0];
            }
            byte[] bytes = file.read(offset, len);
            taken += bytes.length;
            return bytes;
        }
    }
}
