package com.nachtraben.soundstage.core.video;

import java.nio.ByteBuffer;
import java.util.Arrays;

// Reads the fields a client sizes its memory from out of an H.264 sequence parameter set, holding every field it walks
// to the standard's limit first: a hostile set could otherwise make every watching game allocate gigabytes.
final class SpsReader {

    // TRUNCATED is sized but read into its stop bit or past its end, which FFmpeg's decoder accepts on its last try.
    enum Verdict { WITHIN, TRUNCATED, CUT_SHORT, BEYOND_LIMITS }

    // The coded size in macroblocks (map units tall), whether every frame is progressive, and the reference count.
    record Sps(Verdict verdict, long widthInMbs, long heightInMapUnits, boolean frameMbsOnly, long numRefFrames) {
        static Sps of(Verdict verdict) {
            return new Sps(verdict, 0, 0, true, 0);
        }
    }

    private static final int MAX_SPS_ID = 31;
    private static final int MAX_CHROMA_FORMAT = 3;
    private static final int MAX_BIT_DEPTH_MINUS8 = 6;
    private static final int MAX_LOG2_MINUS4 = 12;
    private static final int MAX_ORDER_TYPE = 2;
    private static final int MAX_ORDER_CYCLE = 255;
    private static final int MAX_CPB_COUNT_MINUS1 = 31;
    private static final int EXTENDED_SAR = 255;
    private static final int SCALING_LISTS = 8;
    private static final int SCALING_LISTS_444 = 12;
    // The longest set the limits allow is under 6 KiB, so a longer unit's later bytes are never read.
    private static final int MAX_READ = 16 * 1024;

    private SpsReader() {}

    private static final class CutShort extends Exception {
        CutShort() {
            super(null, null, false, false);
        }
    }

    private static final class Beyond extends Exception {
        Beyond() {
            super(null, null, false, false);
        }
    }

    // The bytes after the unit's header, emulation prevention included. Read as FFmpeg's decoder reads a set: whole
    // without its emulation prevention, then as stored, then cut short, the first that reads being the size it uses.
    static Sps read(ByteBuffer escaped) {
        byte[] read = new byte[Math.min(escaped.remaining(), MAX_READ)];
        escaped.duplicate().get(read);
        int end = unitEnd(read);
        boolean longer = end == read.length && escaped.remaining() > MAX_READ;
        byte[] stored = Arrays.copyOf(read, end);
        byte[] plain = unescape(stored);
        Sps whole = parse(plain, longer ? Long.MAX_VALUE : stopBit(plain));
        if (whole.verdict() == Verdict.WITHIN || whole.verdict() == Verdict.BEYOND_LIMITS) return whole;
        Sps asStored = parse(stored, longer ? Long.MAX_VALUE : 8L * stored.length);
        return asStored.verdict() == Verdict.WITHIN ? asStored : whole;
    }

    // FFmpeg ends a unit at 00 00 01 or 00 00 02.
    private static int unitEnd(byte[] bytes) {
        for (int i = 0; i + 2 < bytes.length; i++) {
            if (bytes[i] == 0 && bytes[i + 1] == 0 && (bytes[i + 2] == 1 || bytes[i + 2] == 2)) return i;
        }
        return bytes.length;
    }

    private static Sps parse(byte[] bytes, long sizeBits) {
        Reader in = new Reader(bytes);
        long references = 0, width = 0, height = 0;
        boolean sized = false, progressive = false;
        try {
            int profile = (int) in.bits(8);
            in.bits(16);
            in.ue(MAX_SPS_ID);
            if (chromaFields(profile)) {
                long chroma = in.ue(MAX_CHROMA_FORMAT);
                if (chroma == 3) in.bits(1);
                in.ue(MAX_BIT_DEPTH_MINUS8);
                in.ue(MAX_BIT_DEPTH_MINUS8);
                in.bits(1);
                if (in.flag()) {
                    int lists = chroma == 3 ? SCALING_LISTS_444 : SCALING_LISTS;
                    for (int i = 0; i < lists; i++) if (in.flag()) scalingList(in, i < 6 ? 16 : 64);
                }
            }
            in.ue(MAX_LOG2_MINUS4);
            long order = in.ue(MAX_ORDER_TYPE);
            if (order == 0) {
                in.ue(MAX_LOG2_MINUS4);
            } else if (order == 1) {
                in.bits(1);
                in.se();
                in.se();
                long cycle = in.ue(MAX_ORDER_CYCLE);
                for (long i = 0; i < cycle; i++) in.se();
            }
            references = in.ue(Long.MAX_VALUE);
            in.bits(1);
            width = in.ue(Long.MAX_VALUE) + 1;
            height = in.ue(Long.MAX_VALUE) + 1;
            sized = true;
            progressive = in.flag();
            if (!progressive) in.bits(1);
            in.bits(1);
            if (in.flag()) for (int i = 0; i < 4; i++) in.ue(Long.MAX_VALUE);
            if (in.flag()) vui(in);
        } catch (CutShort e) {
            if (!sized) return Sps.of(Verdict.CUT_SHORT);
            return new Sps(Verdict.TRUNCATED, width, height, progressive, references);
        } catch (Beyond e) {
            return Sps.of(Verdict.BEYOND_LIMITS);
        }
        Verdict verdict = in.position() > sizeBits ? Verdict.TRUNCATED : Verdict.WITHIN;
        return new Sps(verdict, width, height, progressive, references);
    }

    // Each 00 00 03 loses its 03, as FFmpeg's unit splitter drops it; trailing zeros are past the set's end there.
    static byte[] unescape(byte[] stored) {
        byte[] out = new byte[stored.length];
        int n = 0, zeros = 0;
        for (byte b : stored) {
            if (zeros >= 2 && b == 3) {
                zeros = 0;
                continue;
            }
            zeros = b == 0 ? zeros + 1 : 0;
            out[n++] = b;
        }
        while (n > 0 && out[n - 1] == 0) n--;
        return Arrays.copyOf(out, n);
    }

    // Where the set's stop bit is: the bits before it are the set's, as FFmpeg counts them for its overread check.
    private static long stopBit(byte[] plain) {
        int end = plain.length;
        if (end == 0) return 0;
        return 8L * end - Integer.numberOfTrailingZeros(plain[end - 1] & 0xff) - 1;
    }

    // The profiles whose set carries chroma format, bit depth and scaling lists, as FFmpeg 8.1.2's h264_ps.c lists
    // them: the decoder sizes the picture, so a set is read here as it reads it.
    private static boolean chromaFields(int profile) {
        switch (profile) {
            case 100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 144:
                return true;
            default:
                return false;
        }
    }

    private static void scalingList(Reader in, int size) throws CutShort, Beyond {
        int last = 8;
        int next = 8;
        for (int j = 0; j < size; j++) {
            if (next != 0) {
                long delta = in.se();
                if (delta < -128 || delta > 127) throw new Beyond();
                next = (int) ((last + delta + 256) % 256);
            }
            last = next == 0 ? last : next;
        }
    }

    private static void vui(Reader in) throws CutShort, Beyond {
        if (in.flag() && in.bits(8) == EXTENDED_SAR) in.bits(32);
        if (in.flag()) in.bits(1);
        if (in.flag()) {
            in.bits(4);
            if (in.flag()) in.bits(24);
        }
        if (in.flag()) {
            in.ue(Long.MAX_VALUE);
            in.ue(Long.MAX_VALUE);
        }
        if (in.flag()) in.bits(65);
        if (in.flag()) hrd(in);
        if (in.flag()) hrd(in);
    }

    private static void hrd(Reader in) throws CutShort, Beyond {
        long count = in.ue(MAX_CPB_COUNT_MINUS1);
        in.bits(8);
        for (long i = 0; i <= count; i++) {
            in.ue(Long.MAX_VALUE);
            in.ue(Long.MAX_VALUE);
            in.bits(1);
        }
        in.bits(20);
    }

    // Reads plain bytes and zeros past their end, as FFmpeg's padded buffer does; a code longer than 32 bits is beyond
    // every field's limit, and one still unended past the bytes is cut short.
    private static final class Reader {
        private final byte[] data;
        private long position;

        Reader(byte[] data) {
            this.data = data;
        }

        long position() {
            return position;
        }

        boolean flag() {
            return bit() == 1;
        }

        int bit() {
            long at = position++;
            int index = (int) Math.min(at >>> 3, Integer.MAX_VALUE);
            return index >= data.length ? 0 : (data[index] >>> (7 - (int) (at & 7))) & 1;
        }

        long bits(int n) {
            long v = 0;
            for (int i = 0; i < n; i++) v = (v << 1) | bit();
            return v;
        }

        long ue(long max) throws CutShort, Beyond {
            int leading = 0;
            while (bit() == 0) {
                if (++leading > 32) {
                    if (position > 8L * data.length) throw new CutShort();
                    throw new Beyond();
                }
            }
            long v = (1L << leading) - 1 + bits(leading);
            if (v > max) throw new Beyond();
            return v;
        }

        long se() throws CutShort, Beyond {
            long k = ue(Long.MAX_VALUE);
            return (k & 1) == 1 ? (k + 1) / 2 : -(k / 2);
        }
    }
}
