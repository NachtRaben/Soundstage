package com.nachtraben.soundstage.core.video;

import java.util.EnumMap;
import java.util.Map;

public record VideoCapabilities(int version, Map<VideoCodec, Support> codecs) {

    public static final int VERSION = 5;
    // The rate assumed for a picture whose source states none.
    public static final double ASSUMED_FPS = 30;
    public static final int MAX_SIDE = 8192;

    // `smoothPixelsPerSecond` is how many pixels a second this computer decodes in time, 0 where it has not measured.
    public record Support(boolean decodes, int maxWidth, int maxHeight, boolean tenBit, boolean hdr,
                          long smoothPixelsPerSecond) {
        public static final Support NONE = new Support(false, 0, 0, false, false, 0);

        public Support(boolean decodes, int maxWidth, int maxHeight, boolean tenBit, boolean hdr) {
            this(decodes, maxWidth, maxHeight, tenBit, hdr, 0);
        }
    }

    // A game that has not reported yet.
    public static final VideoCapabilities LEGACY = new VideoCapabilities(1, Map.of());

    public VideoCapabilities {
        Map<VideoCodec, Support> copy = new EnumMap<>(VideoCodec.class);
        copy.putAll(codecs);
        codecs = Map.copyOf(copy);
    }

    public static VideoCapabilities of(Map<VideoCodec, Support> codecs) {
        return new VideoCapabilities(VERSION, codecs);
    }

    // A game that has not reported yet never decides the room's picture.
    public boolean counts() {
        return version >= 2;
    }

    public Support support(VideoCodec codec) {
        return codecs.getOrDefault(codec, Support.NONE);
    }

    // Whether this viewer has proved it can show a picture of this kind at this size; 12 bits is proved by no check.
    public boolean decodes(VideoStream stream, int width, int height) {
        if (stream.bitDepth() > 10) return false;
        Support support = support(stream.codec());
        return decodes(stream.codec(), width, height, stream.deep()) && (!stream.hdr() || support.hdr());
    }

    // Sides compared longer with longer, as decoders bound them: a portrait picture fits where its landscape one does.
    public boolean decodes(VideoCodec codec, int width, int height, boolean tenBit) {
        Support support = support(codec);
        return support.decodes() && Math.max(width, height) <= Math.max(support.maxWidth(), support.maxHeight())
                && Math.min(width, height) <= Math.min(support.maxWidth(), support.maxHeight())
                && (!tenBit || support.tenBit());
    }

    // Whether this viewer decodes the picture in time at its size and rate; one that measured no speed (an older game,
    // or proofs still running) counts wherever it decodes, as before.
    public boolean playsSmoothly(VideoCodec codec, int width, int height, double fps) {
        if (!decodes(codec, width, height, false)) return false;
        long rate = support(codec).smoothPixelsPerSecond();
        return rate <= 0 || (double) width * height * (fps > 0 ? fps : ASSUMED_FPS) <= rate;
    }
}
