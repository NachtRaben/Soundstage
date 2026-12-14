package com.nachtraben.soundstage.client.video.media;

import com.nachtraben.soundstage.core.video.StreamConfigs;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.DecoderProvider;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.proof.Report;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

public final class ModuleCapabilities {

    // The module's large proof clip is 2160p; proving it is taken to prove anything up to the largest size sent.
    static final long UHD_PIXELS = 3840L * 2160;
    // The module's own allowance of dropped pictures, as its Report.smooth applies it.
    static final double SMOOTH_SHARE = 0.95;

    private ModuleCapabilities() {
    }

    // What the proofs showed this computer decodes correctly; 10 bits and HDR only while the picture pass shows them.
    public static VideoCapabilities proven(Report report, boolean deepShown) {
        Map<VideoCodec, VideoCapabilities.Support> told = new EnumMap<>(VideoCodec.class);
        for (VideoCodec codec : VideoCodec.values()) {
            Codec c = StreamConfigs.codec(codec);
            if (report == null || !report.decodes(c, 8)) {
                told.put(codec, VideoCapabilities.Support.NONE);
                continue;
            }
            boolean large = report.largestProven(c, 8) >= UHD_PIXELS;
            // One size is told per codec, so 10 bits are claimed only where they were proved at that size too.
            boolean deep = deepShown && report.decodes(c, 10)
                    && (!large || report.largestProven(c, 10) >= UHD_PIXELS);
            told.put(codec, support(large, deep, smoothPixelsPerSecond(report, c)));
        }
        return VideoCapabilities.of(told);
    }

    // What the providers say they take, before their proofs have run: no picture waits on a notice meanwhile.
    public static VideoCapabilities claimed(Function<VideoDecoderConfig, DecoderProvider.Support> supports,
                                            boolean deepShown) {
        Map<VideoCodec, VideoCapabilities.Support> told = new EnumMap<>(VideoCodec.class);
        for (VideoCodec codec : VideoCodec.values()) {
            VideoStream plain = VideoStream.of(codec);
            if (supports.apply(StreamConfigs.config(plain, null, 1920, 1080)) == DecoderProvider.Support.NO) {
                told.put(codec, VideoCapabilities.Support.NONE);
                continue;
            }
            VideoStream ten = new VideoStream(codec, 10, VideoStream.Transfer.SDR);
            boolean large = supports.apply(StreamConfigs.config(plain, null, 3840, 2160)) != DecoderProvider.Support.NO;
            boolean deep = deepShown && supports.apply(StreamConfigs.config(ten, null, large ? 3840 : 1920,
                    large ? 2160 : 1080)) != DecoderProvider.Support.NO;
            told.put(codec, support(large, deep, 0));
        }
        return VideoCapabilities.of(told);
    }

    // The pixels a second the fastest provider's speed proof
    // decoded, less the module's allowance; 0 when none was timed.
    static long smoothPixelsPerSecond(Report report, Codec codec) {
        return (long) Math.floor(report.smoothPixelRate(codec, 8) * SMOOTH_SHARE);
    }

    private static VideoCapabilities.Support support(boolean large, boolean deep, long smooth) {
        return new VideoCapabilities.Support(true, large ? StreamConfigs.UHD_WIDTH : StreamConfigs.HD_WIDTH,
                large ? StreamConfigs.UHD_HEIGHT : StreamConfigs.HD_HEIGHT, deep, deep, smooth);
    }

    public static boolean decodes(VideoCapabilities caps, VideoStream stream) {
        if (caps == null) return true;
        VideoCapabilities.Support support = caps.support(stream.codec());
        return support.decodes() && (!stream.deep() || support.tenBit() && stream.bitDepth() <= 10);
    }

    // One line for the log: each codec with the largest size proved and whether 10 bits were.
    public static String describe(VideoCapabilities caps) {
        List<String> parts = new ArrayList<>();
        for (VideoCodec codec : VideoCodec.values()) {
            VideoCapabilities.Support s = caps.support(codec);
            if (!s.decodes()) continue;
            String smooth = s.smoothPixelsPerSecond() <= 0 ? ""
                    : String.format(Locale.ROOT, ", %.0f Mpx/s in time", s.smoothPixelsPerSecond() / 1e6);
            parts.add(codec.label() + " up to " + s.maxWidth() + "x" + s.maxHeight() + (s.tenBit() ? " (10-bit)" : "")
                    + smooth);
        }
        return parts.isEmpty() ? "nothing" : String.join(", ", parts);
    }
}
