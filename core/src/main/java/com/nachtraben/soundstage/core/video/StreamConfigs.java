package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.CodecString;
import dev.armadeus.armaweave.media.ColorInfo;
import dev.armadeus.armaweave.media.EncodedChunk;
import dev.armadeus.armaweave.media.VideoDecoderConfig;

public final class StreamConfigs {

    public static final int HD_WIDTH = 1920;
    public static final int HD_HEIGHT = 1088;
    public static final int UHD_WIDTH = 4096;
    public static final int UHD_HEIGHT = 2304;
    private static final int NAL_SPS = 7;
    // H.273's codes: BT.2020 primaries and matrix, and the PQ and HLG transfers.
    private static final int BT2020 = 9;
    private static final int PQ = 16;
    private static final int HLG = 18;

    private StreamConfigs() {
    }

    public static Codec codec(VideoCodec codec) {
        return switch (codec) {
            case H264 -> Codec.AVC;
            case HEVC -> Codec.HEVC;
            case VP9 -> Codec.VP9;
            case AV1 -> Codec.AV1;
        };
    }

    // 0 up to 1080p, 1 up to 4K, 2 beyond: the level a stream of that size needs.
    public static int sizeClass(int width, int height) {
        if (width <= 0 || height <= 0) return 0;
        int longer = Math.max(width, height), shorter = Math.min(width, height);
        if (longer <= HD_WIDTH && shorter <= HD_HEIGHT) return 0;
        if (longer <= UHD_WIDTH && shorter <= UHD_HEIGHT) return 1;
        return 2;
    }

    // The relay names a codec, a depth and a size; H.264's profile and level come from the keyframe's own SPS.
    public static String codecString(VideoStream stream, byte[] keyframe, int width, int height) {
        int size = sizeClass(width, height);
        int depth = stream.bitDepth();
        return switch (stream.codec()) {
            case H264 -> avc(keyframe, size);
            case HEVC -> "hev1." + (depth > 10 ? "4.16" : depth > 8 ? "2.4" : "1.6") + ".L"
                    + (size == 0 ? 120 : size == 1 ? 153 : 183) + ".90";
            case VP9 -> CodecString.vp9(depth > 8 ? 2 : 0, size == 0 ? 40 : size == 1 ? 51 : 61, depth);
            case AV1 -> CodecString.av1(depth > 10 ? 2 : 0, size == 0 ? 8 : size == 1 ? 13 : 17, false, depth);
        };
    }

    // What a copy asks the encoder for: H.264 Main, which every hardware decoder takes, else the stream's own string.
    public static String encoderCodecString(VideoStream stream, int width, int height) {
        int size = sizeClass(width, height);
        if (stream.codec() != VideoCodec.H264) return codecString(stream, null, width, height);
        return CodecString.avc(0x4D, 0, size == 0 ? 0x28 : size == 1 ? 0x33 : 0x34);
    }

    public static String avc(byte[] unit, int size) {
        int sps = spsAt(unit);
        if (sps >= 0) return CodecString.avc(unit[sps + 1] & 0xFF, unit[sps + 2] & 0xFF, unit[sps + 3] & 0xFF);
        return CodecString.avc(0x64, 0, size == 0 ? 0x28 : size == 1 ? 0x33 : 0x34);
    }

    // The index of the first SPS's header byte, found by its start code, or -1.
    public static int spsAt(byte[] unit) {
        if (unit == null) return -1;
        for (int i = 0; i + 6 < unit.length; i++) {
            if (unit[i] != 0 || unit[i + 1] != 0) continue;
            int header = unit[i + 2] == 1 ? i + 3 : unit[i + 2] == 0 && unit[i + 3] == 1 ? i + 4 : -1;
            if (header < 0) continue;
            if (header + 3 < unit.length && (unit[header] & 0x1F) == NAL_SPS) return header;
            i = header - 1;
        }
        return -1;
    }

    public static VideoDecoderConfig config(VideoStream stream, byte[] keyframe, int width, int height) {
        String codec = codecString(stream, keyframe, width, height);
        VideoDecoderConfig.Builder b = VideoDecoderConfig.of(codec, width > 0 ? width : HD_WIDTH,
                height > 0 ? height : 1080).toBuilder().bitDepth(stream.bitDepth()).lowLatency(true);
        if (stream.hdr()) {
            b.color(new ColorInfo(BT2020, stream.transfer() == VideoStream.Transfer.PQ ? PQ : HLG, BT2020, 0, null));
        }
        return b.build();
    }

    // A relay unit is one chunk as it stands: Annex B with parameter sets, an AV1 temporal unit, a VP9 frame.
    public static EncodedChunk chunk(byte[] unit, long ptsMillis, boolean keyframe) {
        return EncodedChunk.builder().data(unit).ptsNanos(ptsMillis * 1_000_000L).key(keyframe).build();
    }
}
