package com.nachtraben.soundstage.core.video;

import java.nio.ByteBuffer;

public final class H264Headers {

    private static final int NAL_TYPE_SPS = 7;
    private static final int NAL_TYPE_SLICE = 1;
    private static final int NAL_TYPE_IDR = 5;

    public static final int MAX_REFERENCES = 16;

    // A parameter set over the standard's limits: no decoder is asked to read it.
    private static final Needs REFUSED = new Needs(0, Integer.MAX_VALUE);

    private H264Headers() {}

    public record Needs(long pixels, int references) {

        public static final Needs NONE = new Needs(0, 0);

        public Needs atLeast(Needs other) {
            return new Needs(Math.max(pixels, other.pixels), Math.max(references, other.references));
        }
    }

    public static Needs needs(byte[] annexB) {
        long largest = 0;
        int references = 0;
        int at = nextSps(annexB, afterStartCode(annexB, 0));
        while (at >= 0) {
            int next = afterStartCode(annexB, at + 1);
            // Trailing zeros stay: FFmpeg reads a set as stored up to the next start code.
            int end = next < 0 ? annexB.length : next - 3;
            ByteBuffer nal = ByteBuffer.wrap(annexB, at + 1, end - at - 1).slice();
            at = nextSps(annexB, next);
            SpsReader.Sps sps = SpsReader.read(nal);
            if (sps.verdict() == SpsReader.Verdict.BEYOND_LIMITS) return REFUSED;
            if (sps.verdict() == SpsReader.Verdict.CUT_SHORT) continue;
            largest = Math.max(largest, codedPixels(sps));
            references = Math.max(references, references(sps));
        }
        return new Needs(largest, references);
    }

    // Whether a unit, keyframe or not, leads with a sequence parameter set to check before the decoder reads it.
    public static boolean carriesSps(byte[] annexB) {
        return nextSps(annexB, afterStartCode(annexB, 0)) >= 0;
    }

    // The next sequence parameter set from at, or -1. Sets come before a unit's pictures, so slices are never walked.
    private static int nextSps(byte[] annexB, int at) {
        while (at >= 0 && at < annexB.length) {
            int type = annexB[at] & 0x1f;
            if (type >= NAL_TYPE_SLICE && type <= NAL_TYPE_IDR) return -1;
            if (type == NAL_TYPE_SPS) return at;
            at = afterStartCode(annexB, at + 1);
        }
        return -1;
    }

    // The index just past the next 00 00 01 at or after from, or -1.
    private static int afterStartCode(byte[] bytes, int from) {
        for (int i = from; i + 2 < bytes.length; i++) {
            if (bytes[i] == 0 && bytes[i + 1] == 0 && bytes[i + 2] == 1) return i + 3;
        }
        return -1;
    }

    public static long codedPixels(byte[] annexB) {
        return needs(annexB).pixels();
    }

    private static int references(SpsReader.Sps sps) {
        if (sps.numRefFrames() < 0 || sps.numRefFrames() > MAX_REFERENCES) return Integer.MAX_VALUE;
        return Math.max(1, (int) sps.numRefFrames());
    }

    private static long codedPixels(SpsReader.Sps sps) {
        long widthInMbs = sps.widthInMbs();
        long heightInMapUnits = sps.heightInMapUnits();
        if (widthInMbs <= 0 || heightInMapUnits <= 0) return Long.MAX_VALUE;
        try {
            return Math.multiplyExact(widthInMbs * 16, heightInMapUnits * (sps.frameMbsOnly() ? 16 : 32));
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }
}
