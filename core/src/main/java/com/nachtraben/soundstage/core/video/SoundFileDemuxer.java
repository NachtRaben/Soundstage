package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.Demuxer;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// A FLAC, WAV or Ogg Opus sound file of more than two channels as one demuxed track, so a run mixes its stereo and taps
// its 5.1 as it does a film's; files of one or two channels stay LavaPlayer's own. Frames are found as the run reads.
public final class SoundFileDemuxer extends Demuxer {

    public static final String PCM_S16 = "pcm_s16le";
    public static final String PCM_S24 = "pcm_s24le";
    private static final int WINDOW = 1 << 16;
    private static final int PCM_FRAMES = 4096;
    private static final int OPUS_RATE = 48_000;
    private static final int OGG_HEADER = 27;
    // No sound sample is near this; a damaged file is cut here rather than read as one sample to its end.
    static final int MAX_SAMPLE_BYTES = 4 << 20;
    private static final int SEEK_POINT = 18;
    private static final long PLACEHOLDER = -1;

    private enum Kind { FLAC, WAV, OPUS }

    private final ByteSource source;
    private final Kind kind;
    private final MediaTrack track;
    private final long length;
    private final long durationNanos;
    private final List<long[]> pieces = new ArrayList<>();
    private long scanAt;
    private long nextUnits;
    private long primingNanos;
    private boolean done;
    private int fixedBlock;
    private int bytesPerFrame;
    private long dataEnd;
    private final List<Long> pending = new ArrayList<>();
    private long pendingBytes;
    private long firstFrameAt;
    private int oggSerial;
    private long[] seekSamples = new long[0];
    private long[] seekOffsets = new long[0];
    private byte[] window = new byte[0];
    private long windowAt = -1;

    private SoundFileDemuxer(ByteSource source, Kind kind, MediaTrack track, long scanAt, long durationNanos) {
        this.source = source;
        this.kind = kind;
        this.track = track;
        this.length = source.length();
        this.scanAt = scanAt;
        this.durationNanos = durationNanos;
        audio = track;
        addTrack(track);
    }

    // The priming its times keep, which a player drops: an Ogg Opus file's pre-skip, as its pages count it from the
    // first packet. FLAC and WAV have none.
    public long primingNanos() {
        return primingNanos;
    }

    public static boolean looksLike(byte[] head) {
        if (head.length < 12) return false;
        String start = new String(head, 0, 4, StandardCharsets.US_ASCII);
        return start.equals("fLaC") || start.equals("OggS")
                || start.equals("RIFF") && new String(head, 8, 4, StandardCharsets.US_ASCII).equals("WAVE");
    }

    // Null when the file is none of these, or has two channels or fewer.
    public static SoundFileDemuxer open(ByteSource source) throws IOException {
        byte[] head = source.read(0, 12);
        if (!looksLike(head)) return null;
        return switch (new String(head, 0, 4, StandardCharsets.US_ASCII)) {
            case "fLaC" -> flac(source);
            case "OggS" -> opus(source);
            default -> wav(source);
        };
    }

    private static MediaTrack track(Codec codec, String name, int rate, int channels, byte[] config, long units) {
        MediaTrack t = new MediaTrack();
        t.handler = "soun";
        t.codecId = codec;
        t.codec = name;
        t.id = 1;
        t.timescale = rate;
        t.sampleRate = rate;
        t.channels = channels;
        t.config = config;
        t.durationUnits = Math.max(0, units);
        t.defaultTrack = true;
        return t;
    }

    private static SoundFileDemuxer flac(ByteSource source) throws IOException {
        byte[] info = source.read(4, 38);
        if (info.length < 38 || (info[0] & 0x7f) != 0) return null;
        int rate = ((info[14] & 0xff) << 12) | ((info[15] & 0xff) << 4) | ((info[16] & 0xff) >> 4);
        int channels = ((info[16] >> 1) & 7) + 1;
        long samples = ((long) (info[17] & 0x0f) << 32) | ByteBuffer.wrap(info, 18, 4).getInt() & 0xffffffffL;
        if (channels <= 2 || rate <= 0) return null;
        long at = 4;
        byte[] seekTable = new byte[0];
        while (true) {
            byte[] header = source.read(at, 4);
            if (header.length < 4) return null;
            int size = ((header[1] & 0xff) << 16) | ((header[2] & 0xff) << 8) | (header[3] & 0xff);
            if ((header[0] & 0x7f) == 3) seekTable = source.read(at + 4, size);
            at += 4 + size;
            if ((header[0] & 0x80) != 0) break;
        }
        byte[] config = source.read(0, 42);
        MediaTrack t = track(Codec.FLAC, "flac", rate, channels, config, samples);
        SoundFileDemuxer d = new SoundFileDemuxer(source, Kind.FLAC, t, at, nanosOf(samples, rate));
        d.fixedBlock = ((info[4] & 0xff) << 8) | (info[5] & 0xff);
        d.firstFrameAt = at;
        d.seekPoints(seekTable);
        return d;
    }

    // Split so a very long file's sample count times a billion cannot overflow.
    static long nanosOf(long samples, int rate) {
        return samples / rate * 1_000_000_000L + samples % rate * 1_000_000_000L / rate;
    }

    private static SoundFileDemuxer wav(ByteSource source) throws IOException {
        long at = 12;
        int channels = 0;
        int rate = 0;
        int bits = 0;
        int align = 0;
        while (true) {
            byte[] chunk = source.read(at, 8);
            if (chunk.length < 8) return null;
            String id = new String(chunk, 0, 4, StandardCharsets.US_ASCII);
            long size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xffffffffL;
            if (id.equals("fmt ")) {
                ByteBuffer f = ByteBuffer.wrap(source.read(at + 8,
                        (int) Math.min(size, 40))).order(ByteOrder.LITTLE_ENDIAN);
                if (f.remaining() < 16) return null;
                int tag = f.getShort() & 0xffff;
                channels = f.getShort() & 0xffff;
                rate = f.getInt();
                f.getInt();
                align = f.getShort() & 0xffff;
                bits = f.getShort() & 0xffff;
                if (tag == 0xfffe && f.remaining() >= 10) {
                    f.position(f.position() + 8);
                    tag = f.getShort() & 0xffff;
                }
                if (tag != 1) return null;
            } else if (id.equals("data")) {
                if (channels <= 2 || rate <= 0 || bits != 16 && bits != 24 || align != channels * bits / 8) return null;
                long end = size == 0 || size == 0xffffffffL ? source.length() : Math.min(at + 8 + size,
                        source.length());
                long frames = (end - at - 8) / align;
                MediaTrack t = track(Codec.UNKNOWN, bits == 16 ? PCM_S16 : PCM_S24, rate, channels, new byte[0],
                        frames);
                t.bitDepth = bits;
                SoundFileDemuxer d = new SoundFileDemuxer(source, Kind.WAV, t, at + 8, nanosOf(frames, rate));
                d.bytesPerFrame = align;
                d.dataEnd = at + 8 + frames * align;
                return d;
            }
            at += 8 + size + (size & 1);
        }
    }

    private static SoundFileDemuxer opus(ByteSource source) throws IOException {
        byte[] page = source.read(0, OGG_HEADER + 255);
        if (page.length < OGG_HEADER + 1) return null;
        int segments = page[26] & 0xff;
        if (page.length < OGG_HEADER + segments) return null;
        long at = OGG_HEADER + segments;
        int size = 0;
        for (int i = 0; i < segments; i++) size += page[OGG_HEADER + i] & 0xff;
        byte[] head = source.read(at, size);
        if (head.length < 19 || !new String(head, 0, 8, StandardCharsets.US_ASCII).equals("OpusHead")) return null;
        int channels = head[9] & 0xff;
        int preSkip = ((head[11] & 0xff) << 8) | (head[10] & 0xff);
        if (channels <= 2) return null;
        long samples = Math.max(0, lastGranule(source) - preSkip);
        MediaTrack t = track(Codec.OPUS, "opus", OPUS_RATE, channels, head, samples);
        SoundFileDemuxer d = new SoundFileDemuxer(source, Kind.OPUS, t, at + size,
                nanosOf(samples, OPUS_RATE));
        d.nextUnits = -1;
        d.oggSerial = serialOf(page);
        d.primingNanos = nanosOf(preSkip, OPUS_RATE);
        return d;
    }

    private static long lastGranule(ByteSource source) {
        long end = source.length();
        if (end <= 0) return 0;
        long from = Math.max(0, end - WINDOW);
        byte[] tail = source.read(from, (int) (end - from));
        for (int i = tail.length - OGG_HEADER; i >= 0; i--) {
            if (tail[i] == 'O' && tail[i + 1] == 'g' && tail[i + 2] == 'g' && tail[i + 3] == 'S') {
                return ByteBuffer.wrap(tail, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).getLong();
            }
        }
        return 0;
    }

    @Override
    public long durationNanos() {
        return durationNanos;
    }

    @Override
    public synchronized boolean complete() {
        return done;
    }

    @Override
    public synchronized long indexedNanos() {
        return done ? Long.MAX_VALUE : track.count == 0 ? 0 : track.lastPtsNanos();
    }

    // Finds frames up to the time; the run asks a little ahead of where it plays.
    @Override
    public synchronized void want(long nanos) {
        long units = nanos <= 0 ? 0 : nanos / 1_000_000_000L * track.timescale
                + nanos % 1_000_000_000L * track.timescale / 1_000_000_000L;
        while (!done && (track.count == 0 || track.dtsAt(track.count - 1) <= units)) {
            switch (kind) {
                case WAV -> nextPcm();
                case FLAC -> nextFlac();
                case OPUS -> nextOggPage();
            }
        }
    }

    // A fresh run starts at the frame before the time, so it does not find every frame from the file's start.
    @Override
    public synchronized long seek(long nanos) {
        if (track.count == 0) {
            long units = nanos <= 0 ? 0 : nanos / 1_000_000_000L * track.timescale
                    + nanos % 1_000_000_000L * track.timescale / 1_000_000_000L;
            if (kind == Kind.FLAC) scanAt = flacFrameBefore(units);
            else if (kind == Kind.WAV) pcmFrom(units);
        }
        want(nanos);
        return 0;
    }

    // From the seek table's point before the time, then halving what lies after it by each frame header's own sample
    // number, down to one window to read through.
    private long flacFrameBefore(long units) {
        long low = firstFrameAt;
        for (int i = seekSamples.length - 1; i >= 0; i--) {
            if (seekSamples[i] <= units && firstFrameAt + seekOffsets[i] < length) {
                low = firstFrameAt + seekOffsets[i];
                break;
            }
        }
        long best = low;
        long high = length;
        while (high - low > WINDOW) {
            long middle = low + (high - low) / 2;
            long[] found = flacFrameFrom(middle, high);
            if (found == null || found[1] > units) {
                high = middle;
            } else {
                best = found[0];
                low = found[0] + 1;
            }
        }
        return best;
    }

    private void pcmFrom(long units) {
        long frames = Math.min(units / PCM_FRAMES * PCM_FRAMES, Math.max(0, dataEnd - scanAt) / bytesPerFrame);
        scanAt += frames * bytesPerFrame;
        nextUnits = frames;
    }

    private void seekPoints(byte[] table) {
        int points = table.length / SEEK_POINT;
        long[] samples = new long[points];
        long[] offsets = new long[points];
        int kept = 0;
        ByteBuffer b = ByteBuffer.wrap(table);
        for (int i = 0; i < points; i++) {
            long sample = b.getLong(i * SEEK_POINT);
            long offset = b.getLong(i * SEEK_POINT + 8);
            if (sample == PLACEHOLDER || offset < 0 || kept > 0 && sample <= samples[kept - 1]) continue;
            samples[kept] = sample;
            offsets[kept++] = offset;
        }
        seekSamples = Arrays.copyOf(samples, kept);
        seekOffsets = Arrays.copyOf(offsets, kept);
    }

    // The file's bytes from `at`, served from the window last read where it holds them.
    private byte[] bytes(long at, int n) {
        if (windowAt < 0 || at < windowAt || at + n > windowAt + window.length) {
            windowAt = at;
            window = source.read(at, (int) Math.min(Math.max(n, WINDOW), length - at));
        }
        int from = (int) (at - windowAt);
        return Arrays.copyOfRange(window, from, Math.min(window.length, from + n));
    }

    // Makes the window hold `at` and returns its index there: a scan reads each window once, not once per frame.
    private int fillWindow(long at) {
        if (windowAt < 0 || at < windowAt || at + 2 > windowAt + window.length) {
            windowAt = at;
            window = source.read(at, (int) Math.min(WINDOW, length - at));
        }
        return (int) (at - windowAt);
    }

    @Override
    public synchronized byte[] sample(MediaTrack t, int i) {
        if (t != track || i < 0 || i >= track.count) return new byte[0];
        if (kind != Kind.OPUS) return source.read(track.offsetAt(i), track.sizeAt(i));
        long[] parts = pieces.get(i);
        byte[] out = new byte[track.sizeAt(i)];
        int at = 0;
        for (int p = 0; p < parts.length; p += 2) {
            byte[] part = source.read(parts[p], (int) parts[p + 1]);
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    private void nextPcm() {
        long bytes = Math.min((long) PCM_FRAMES * bytesPerFrame, dataEnd - scanAt);
        if (bytes <= 0) {
            done = true;
            return;
        }
        track.append(scanAt, (int) bytes, nextUnits, 0, true);
        nextUnits += bytes / bytesPerFrame;
        scanAt += bytes;
    }

    // A frame runs from its header to the next valid header whose sample number follows it, or to the file's end. A
    // damaged follower is passed over: the frame then ends at the first valid header further on, within a bound.
    private void nextFlac() {
        long[] here = flacHeaderAt(scanAt);
        if (here == null) {
            done = true;
            return;
        }
        long first = firstSample(here);
        long following = first + here[1];
        long at = scanAt + here[0];
        long bound = Math.min(length, scanAt + MAX_SAMPLE_BYTES);
        long resync = -1;
        long[] next;
        while ((next = flacFrameFrom(at, bound)) != null) {
            if (next[1] > following && resync < 0) resync = next[0];
            if (next[1] == following) {
                track.append(scanAt, (int) (next[0] - scanAt), first, 0, true);
                scanAt = next[0];
                return;
            }
            at = next[0] + 1;
        }
        long end = resync >= 0 ? resync : bound;
        track.append(scanAt, (int) (end - scanAt), first, 0, true);
        scanAt = end;
        done = resync < 0;
    }

    // The first frame header from `at` up to `end`: {its place, its first sample}; null if there is none.
    private long[] flacFrameFrom(long at, long end) {
        while (at < end) {
            int from = fillWindow(at);
            // A header read below can move the window, so this scan keeps its own view of it.
            byte[] scan = window;
            long base = windowAt;
            int to = (int) Math.max(from, Math.min(scan.length, end - base));
            if (to - from < 2) return null;
            for (int i = from; i + 1 < to; i++) {
                if ((scan[i] & 0xff) != 0xff || (scan[i + 1] & 0xfe) != 0xf8) continue;
                long[] header = flacHeaderAt(base + i);
                if (header != null) return new long[] {base + i, firstSample(header)};
            }
            at = base + to - 1;
        }
        return null;
    }

    private long firstSample(long[] header) {
        return fixedBlock > 0 && header[3] == 0 ? header[2] * fixedBlock : header[2];
    }

    // {header length, block size, frame or sample number, 0 for fixed blocks or 1 for variable}; null if not a header.
    private long[] flacHeaderAt(long at) {
        byte[] h = bytes(at, 16);
        if (h.length < 6 || (h[0] & 0xff) != 0xff || (h[1] & 0xfe) != 0xf8) return null;
        int sizeCode = (h[2] & 0xff) >> 4;
        int rateCode = h[2] & 0x0f;
        int assignment = (h[3] & 0xff) >> 4;
        if (sizeCode == 0 || rateCode == 15 || assignment + 1 != track.channels || (h[3] & 1) != 0
                || ((h[3] >> 1) & 7) == 3) {
            return null;
        }
        int i = 4;
        int lead = h[i] & 0xff;
        if (lead >= 0x80 && lead < 0xc0 || lead == 0xff) return null;
        int extra = lead < 0x80 ? 0 : lead == 0xfe ? 6 : Integer.numberOfLeadingZeros(~lead << 24) - 1;
        if (i + 1 + extra + 3 > h.length) return null;
        long number = extra == 0 ? lead : lead & (0x3f >> extra);
        for (int k = 1; k <= extra; k++) {
            int c = h[i + k] & 0xff;
            if ((c & 0xc0) != 0x80) return null;
            number = (number << 6) | (c & 0x3f);
        }
        i += 1 + extra;
        int block;
        if (sizeCode == 1) block = 192;
        else if (sizeCode <= 5) block = 576 << (sizeCode - 2);
        else if (sizeCode == 6) block = (h[i++] & 0xff) + 1;
        else if (sizeCode == 7) block = (((h[i++] & 0xff) << 8) | (h[i++] & 0xff)) + 1;
        else block = 256 << (sizeCode - 8);
        if (rateCode == 12) i++;
        else if (rateCode == 13 || rateCode == 14) i += 2;
        if (i >= h.length || crc8(h, i) != (h[i] & 0xff)) return null;
        return new long[]{i + 1, block, number, (h[1] & 1)};
    }

    static int crc8(byte[] data, int length) {
        int crc = 0;
        for (int i = 0; i < length; i++) {
            crc ^= data[i] & 0xff;
            for (int b = 0; b < 8; b++) crc = (crc & 0x80) != 0 ? ((crc << 1) ^ 0x07) & 0xff : (crc << 1) & 0xff;
        }
        return crc;
    }

    private static int serialOf(byte[] page) {
        return ByteBuffer.wrap(page, 14, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    // One page: each packet it completes becomes a sample; a packet carried over keeps its earlier pieces.
    private void nextOggPage() {
        byte[] header = scanAt + OGG_HEADER <= length ? source.read(scanAt, OGG_HEADER + 255) : new byte[0];
        if (header.length < OGG_HEADER || header[0] != 'O' || header[1] != 'g' || header[2] != 'g'
                || header[3] != 'S') {
            done = true;
            return;
        }
        int segments = header[26] & 0xff;
        // A page of another stream (a chained file) is not this track's sound.
        if (header.length < OGG_HEADER + segments || serialOf(header) != oggSerial) {
            done = true;
            return;
        }
        long at = scanAt + OGG_HEADER + segments;
        int run = 0;
        long runStart = at;
        for (int s = 0; s < segments; s++) {
            int lace = header[OGG_HEADER + s] & 0xff;
            run += lace;
            if (lace == 255 && s < segments - 1) continue;
            if (run > 0) {
                pending.add(runStart);
                pending.add((long) run);
                pendingBytes += run;
                // A packet carried over page after page never completes, so its size is checked as it grows.
                if (pendingBytes > MAX_SAMPLE_BYTES) {
                    done = true;
                    return;
                }
            }
            if (lace < 255) packet();
            runStart += run;
            run = 0;
        }
        scanAt = runStart + run;
    }

    // OpusTags is the first packet after the head; it is skipped, and each audio packet is timed by its TOC.
    private void packet() {
        long[] parts = new long[pending.size()];
        int total = (int) pendingBytes;
        for (int p = 0; p < parts.length; p++) parts[p] = pending.get(p);
        pending.clear();
        pendingBytes = 0;
        if (total == 0) return;
        byte[] toc = source.read(parts[0], (int) Math.min(2, parts[1]));
        if (nextUnits < 0) {
            nextUnits = 0;
            if (total >= 8 && new String(source.read(parts[0], 8), StandardCharsets.US_ASCII).equals("OpusTags")) {
                return;
            }
        }
        track.append(parts[0], total, nextUnits, 0, true);
        pieces.add(parts);
        nextUnits += opusSamples(toc);
    }

    static int opusSamples(byte[] packet) {
        if (packet.length == 0) return 0;
        int config = (packet[0] & 0xff) >> 3;
        int frame;
        if (config < 12) frame = new int[]{480, 960, 1920, 2880}[config & 3];
        else if (config < 16) frame = (config & 1) == 0 ? 480 : 960;
        else frame = new int[]{120, 240, 480, 960}[config & 3];
        int code = packet[0] & 3;
        int frames = code == 0 ? 1 : code < 3 ? 2 : packet.length > 1 ? packet[1] & 0x3f : 0;
        return frame * frames;
    }

    @Override
    public void close() {
        source.close();
    }
}
