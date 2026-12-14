package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.EbmlReader;
import dev.armadeus.armaweave.media.container.WebmDemuxer;
import java.io.IOException;

// A Matroska header, read before the media engine walks it: refused when it holds more than a film's elements before
// its first cluster (a film holds about ten), and asked for the priming a track declares.
public final class MatroskaHeader {

    public static final int MAX_ELEMENTS = 1024;
    // As the media engine's own reader, which stops where FFmpeg and Firefox do.
    static final int MAX_TRACKS = 1000;
    // A muxer writes a dozen or so fields to a track entry.
    static final int MAX_ENTRY_FIELDS = 64;
    static final long ID_TRACKS = 0x1654AE6BL;
    static final long ID_TRACK_ENTRY = 0xAE;
    static final long ID_TRACK_NUMBER = 0xD7;
    static final long ID_CODEC_DELAY = 0x56AA;
    // No codec primes for longer: an Opus pre-skip, the largest, holds 65,535 samples, 1.4 s.
    static final long MAX_CODEC_DELAY_NANOS = 2_000_000_000L;
    private static final long NOTHING = -1;
    private static final long OTHER_TRACK = -2;

    private MatroskaHeader() {
    }

    // Refuses a Matroska or WebM file holding more than MAX_ELEMENTS elements before its first cluster. Any other file
    // passes untouched.
    public static void check(ByteSource source) throws IOException {
        walk(new EbmlReader(source), source, NOTHING);
    }

    // The priming a track's CodecDelay declares, which a player drops: 0 for none or more than any codec primes; -1 for
    // another file, or a track not listed before the first cluster or past its limits. Refused where check refuses.
    public static long codecDelayNanos(ByteSource source, long trackNumber) throws IOException {
        EbmlReader reader = new EbmlReader(source);
        EbmlReader.Element tracks = walk(reader, source, ID_TRACKS);
        return tracks == null ? -1 : codecDelayNanos(reader, tracks, trackNumber);
    }

    // The top-level element with this id before the first cluster; null for any other file, or a header that ends
    // or cannot be walked first.
    private static EbmlReader.Element walk(EbmlReader reader, ByteSource source, long id) throws IOException {
        if (!WebmDemuxer.looksLikeWebm(source.read(0, 4))) return null;
        EbmlReader.Element ebml = reader.element(0);
        if (ebml == null || ebml.sizeUnknown()) return null;
        EbmlReader.Element segment = reader.element(ebml.end());
        if (segment == null || segment.id() != MatroskaCues.ID_SEGMENT) return null;
        long pos = segment.bodyPosition();
        for (int elements = 1; ; elements++) {
            EbmlReader.Element e = reader.element(pos);
            if (e == null || e.id() == MatroskaCues.ID_CLUSTER || e.sizeUnknown() || e.end() < 0) return null;
            if (elements > MAX_ELEMENTS) throw new IOException("its header holds more elements than a film's");
            if (e.id() == id) return e;
            pos = e.end();
        }
    }

    private static long codecDelayNanos(EbmlReader reader, EbmlReader.Element tracks, long trackNumber) {
        int entries = 0;
        for (EbmlReader.Element entry : reader.children(tracks)) {
            if (entry.id() != ID_TRACK_ENTRY) continue;
            if (++entries > MAX_TRACKS) return -1;
            long delay = entryDelay(reader, entry, trackNumber);
            if (delay != OTHER_TRACK) return delay;
        }
        return -1;
    }

    // The wanted track's delay as codecDelayNanos gives it, read only as far as its number and delay; OTHER_TRACK for
    // another track's entry, read only as far as its number.
    private static long entryDelay(EbmlReader reader, EbmlReader.Element entry, long trackNumber) {
        boolean wanted = false, delayRead = false;
        long delay = 0;
        int fields = 0;
        for (EbmlReader.Element field : reader.children(entry)) {
            if (++fields > MAX_ENTRY_FIELDS) return -1;
            if (field.id() == ID_TRACK_NUMBER) {
                if (reader.uint(field, -1) != trackNumber) return OTHER_TRACK;
                wanted = true;
            } else if (field.id() == ID_CODEC_DELAY) {
                delay = reader.uint(field, 0);
                delayRead = true;
            }
            if (wanted && delayRead) break;
        }
        if (!wanted) return OTHER_TRACK;
        return delay > 0 && delay <= MAX_CODEC_DELAY_NANOS ? delay : 0;
    }
}
