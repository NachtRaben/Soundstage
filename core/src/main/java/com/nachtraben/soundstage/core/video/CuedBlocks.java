package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.BufferedSource;
import dev.armadeus.armaweave.media.container.EbmlReader;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// A far Matroska file's subtitle track read through its Cues, each wanted block by its own ranged reads, never the film
// between. A seek needs only the table, and blocks read lately are kept, so a seek back asks for none of them again.
public final class CuedBlocks implements SubtitleBlocks {
    static final long GROUP_BYTES = 4096;
    // A seek reads from this far before its place, so a picture shown across it is found; reading back as far as a
    // picture may last, minutes, would make every jump slow.
    static final long LOOK_BACK_NANOS = 30_000_000_000L;

    // Every subtitle block of a long film is a few thousand; a table past this is not a film's.
    public static final int MAX_ENTRIES = 65_536;
    static final long ENTRY_BYTES = 4 * Long.BYTES;
    // Blocks are read in parts this size, most in one; the parts read lately are kept for a seek back.
    static final int FIRST_READ = 4096;
    static final long MAX_KEPT_BYTES = 2L * 1024 * 1024;
    // Places the Cues name that hold no cluster are remembered, so each costs one request; past this many, it ends.
    static final int MAX_BAD_CLUSTERS = 1024;
    // The last cue's length when neither it nor the file says how long it or the film is.
    static final long LAST_CUE_NANOS = 5_000_000_000L;

    private final CuedFile file;
    private final RangedSource source;
    private final BufferedSource parts;
    private final EbmlReader reader;
    private final int trackIndex;
    private final boolean picturesOnly;
    private final Set<Long> badClusters = new HashSet<>();
    private CuedFile.Index index;
    private MediaTrack track;
    private MatroskaCues.Table table;
    private int first;

    // picturesOnly refuses a track that is not a picture subtitle, as a library's picture key names.
    public CuedBlocks(CuedFile file, RangedSource source, int trackIndex, boolean picturesOnly) {
        this.file = file;
        this.source = source;
        this.parts = (BufferedSource) BufferedSource.of(source, FIRST_READ, MAX_KEPT_BYTES);
        this.reader = new EbmlReader(parts);
        this.trackIndex = trackIndex;
        this.picturesOnly = picturesOnly;
    }

    @Override
    public void seek(long fromNanos) throws IOException {
        if (table == null) load();
        first = firstFrom(fromNanos - LOOK_BACK_NANOS);
    }

    private int firstFrom(long nanos) {
        int lo = 0;
        int hi = table.count();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (table.startNanos()[mid] < nanos) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private void load() throws IOException {
        index = file.index(source);
        List<MediaTrack> tracks = index.tracks();
        track = trackIndex >= 0 && trackIndex < tracks.size() ? tracks.get(trackIndex) : null;
        if (track == null) throw new IOException("the file has no track " + trackIndex);
        if (picturesOnly && !SubtitleSamples.PGS.equals(track.codec) && !SubtitleSamples.VOBSUB.equals(track.codec)) {
            throw new IOException("track " + trackIndex + " holds no picture subtitles");
        }
        table = MatroskaCues.table(index.cues(), track.id, index.segmentBody(), index.length(), MAX_ENTRIES);
        if (table.count() == 0) throw new IOException("its Cues name none of the subtitle track's blocks");
    }

    @Override
    public int first() {
        return first;
    }

    @Override
    public MediaTrack track() {
        return track;
    }

    @Override
    public List<MediaTrack> tracks() {
        return index == null ? List.of() : index.tracks();
    }

    @Override
    public int count() {
        return table == null ? 0 : table.count();
    }

    @Override
    public long startNanos(int i) {
        return table.startNanos()[i];
    }

    @Override
    public long durationNanos(int i) {
        long named = table.durationNanos()[i];
        if (named > 0) return named;
        return i + 1 < table.count() ? Math.max(0, table.startNanos()[i + 1] - table.startNanos()[i]) : 0;
    }

    @Override
    public long endNanos() {
        if (table == null) return 0;
        long last = table.startNanos()[table.count() - 1];
        return index.durationNanos() > last ? index.durationNanos() : last + LAST_CUE_NANOS;
    }

    // A damaged entry, one the file does not back, throws IllegalArgumentException and is skipped; a failed fetch or a
    // limit reached throws IOException and ends the track.
    @Override
    public byte[] sample(int i, int maxBytes) throws IOException {
        long at = clusterBody(table.cluster()[i]) + table.relative()[i];
        EbmlReader.Element head = reader.element(at);
        failed();
        if (head == null || head.sizeUnknown()) throw new IllegalArgumentException("not a block");
        // The block's own head, the frame's few bytes of track, time and flags, and a group's other children come with
        // its data.
        if (head.size() > maxBytes + GROUP_BYTES) return null;
        int whole = head.headerLength() + (int) head.size();
        byte[] element = parts.read(at, whole);
        failed();
        if (element.length < whole) {
            throw new IllegalArgumentException("the file ends where its index says there is more");
        }
        byte[] frame = track.decode(MatroskaCues.frame(element, track.id));
        if (frame.length == 0) throw new IllegalArgumentException("a block that cannot be decoded");
        return frame;
    }

    private long clusterBody(long cluster) throws IOException {
        if (badClusters.contains(cluster)) throw new IllegalArgumentException("the Cues point at no cluster");
        long body = MatroskaCues.clusterBody(reader, cluster);
        failed();
        if (body < 0) {
            if (badClusters.size() >= MAX_BAD_CLUSTERS) {
                throw new IOException("its Cues point at more damaged places than this mod skips");
            }
            badClusters.add(cluster);
            throw new IllegalArgumentException("the Cues point at no cluster");
        }
        return body;
    }

    private void failed() throws IOException {
        if (source.failure() != null) throw source.failure();
    }

    @Override
    public boolean complete() {
        return true;
    }

    @Override
    public long indexedNanos() {
        return Long.MAX_VALUE;
    }

    // The parts kept for a seek back are the ones read last, so the window needs nothing more.
    @Override
    public void playing(long positionNanos, long wantNanos) {
    }

    @Override
    public long heldBytes() {
        return tableBytes() + source.keptBytes() + parts.heldBytes();
    }

    @Override
    public long tableBytes() {
        return table == null ? 0 : (table.count() + badClusters.size()) * ENTRY_BYTES;
    }

    public long fetchedBytes() {
        return source.fetchedBytes();
    }

    @Override
    public void close() {
        source.close();
    }
}
