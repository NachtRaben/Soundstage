package com.nachtraben.soundstage.core.video;

import java.util.Objects;

// What a run of picture units is: the codec they are in, the bits a sample has and how its brightness is coded.
public record VideoStream(VideoCodec codec, int bitDepth, Transfer transfer) {

    public enum Transfer {
        SDR,
        PQ,
        HLG;

        public static Transfer ofOrdinal(int ordinal) {
            Transfer[] all = values();
            return ordinal >= 0 && ordinal < all.length ? all[ordinal] : null;
        }
    }

    public static final int BYTES = 3;

    public static final VideoStream H264 = of(VideoCodec.H264);

    public VideoStream {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(transfer, "transfer");
        if (bitDepth != 8 && bitDepth != 10 && bitDepth != 12) {
            throw new IllegalArgumentException("a sample of " + bitDepth + " bits");
        }
        if (transfer != Transfer.SDR && bitDepth < 10) {
            throw new IllegalArgumentException(transfer + " in " + bitDepth + " bits");
        }
    }

    public static VideoStream of(VideoCodec codec) {
        return new VideoStream(codec, 8, Transfer.SDR);
    }

    // The streams an older client was already told of by the codec byte alone: 8-bit SDR H.264 or HEVC.
    public boolean legacy() {
        return bitDepth == 8 && transfer == Transfer.SDR && !codec.outsideTs();
    }

    public boolean deep() {
        return bitDepth > 8;
    }

    public boolean hdr() {
        return transfer != Transfer.SDR;
    }

    public int bytesPerSample() {
        return deep() ? 2 : 1;
    }

    public byte[] encode() {
        return new byte[] {(byte) codec.ordinal(), (byte) bitDepth, (byte) transfer.ordinal()};
    }

    // An older sender names the codec alone, or nothing: 8-bit SDR. Anything else that does not parse is refused.
    public static VideoStream decode(byte[] bytes) {
        if (bytes.length == 0) return H264;
        VideoCodec[] codecs = VideoCodec.values();
        int codec = bytes[0];
        if (codec < 0 || codec >= codecs.length) throw new IllegalArgumentException("codec " + codec);
        if (bytes.length != BYTES) throw new IllegalArgumentException(bytes.length + " bytes name a stream");
        Transfer transfer = Transfer.ofOrdinal(bytes[2]);
        if (transfer == null) throw new IllegalArgumentException("transfer " + bytes[2]);
        return new VideoStream(codecs[codec], bytes[1], transfer);
    }

    public String describe() {
        return codec.label() + " " + bitDepth + "-bit " + transfer;
    }
}
