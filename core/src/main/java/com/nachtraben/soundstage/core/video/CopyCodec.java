package com.nachtraben.soundstage.core.video;

import java.util.List;

// A copy's stream per room: the smallest codec every watcher decodes that the server encodes. The card keeps a 10-bit
// picture's depth and transfer; the processor makes 8-bit SDR, an HDR picture tone mapped by the encoder.
public final class CopyCodec {

    // Whether the server makes this stream at this size: its graphics card, or its processor's encoders.
    public interface Encodes {
        boolean encodes(VideoStream stream, int width, int height);
    }

    // Whether every watcher who reported what it decodes shows this stream at this size.
    public interface Room {
        Room ANY = (stream, width, height) -> true;

        boolean shows(VideoStream stream, int width, int height);
    }

    static final List<VideoCodec> SMALLEST_FIRST = List.of(VideoCodec.AV1, VideoCodec.HEVC, VideoCodec.VP9,
            VideoCodec.H264);
    static final List<VideoCodec> DEEP_SMALLEST_FIRST = List.of(VideoCodec.AV1, VideoCodec.HEVC);
    // On the processor the encode is the cost, so the cheapest codec to make comes first.
    static final List<VideoCodec> CHEAPEST_FIRST = List.of(VideoCodec.H264, VideoCodec.VP9, VideoCodec.AV1);

    private CopyCodec() {
    }

    // source may be null when nothing is known of it, which is taken as SDR. Null when no stream fits both.
    public static VideoStream onCard(VideoStream source, Room room, Encodes card, int width, int height) {
        boolean deep = source != null && (source.deep() || source.hdr());
        return choose(deep ? DEEP_SMALLEST_FIRST : SMALLEST_FIRST, deep ? source : null, room, card, width, height);
    }

    public static VideoStream onProcessor(Room room, Encodes software, int width, int height) {
        return choose(CHEAPEST_FIRST, null, room, software, width, height);
    }

    // deep is the 10-bit source whose transfer each copy keeps, or null for 8-bit SDR copies.
    private static VideoStream choose(List<VideoCodec> codecs, VideoStream deep, Room room, Encodes encodes, int width,
                                      int height) {
        for (VideoCodec codec : codecs) {
            VideoStream copy = deep != null ? new VideoStream(codec, 10, deep.transfer()) : VideoStream.of(codec);
            if (room.shows(copy, width, height) && encodes.encodes(copy, width, height)) return copy;
        }
        return null;
    }

    // The bitrate of a copy in this codec, from the H.264 rate its size is given: AV1 and HEVC keep a like picture with
    // less. The shares are estimates, not measurements.
    public static int kbps(VideoCodec codec, int h264Kbps) {
        return switch (codec) {
            case AV1 -> h264Kbps * 2 / 3;
            case HEVC, VP9 -> h264Kbps * 3 / 4;
            default -> h264Kbps;
        };
    }
}
