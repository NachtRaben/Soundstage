package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.tools.Units;
import dev.lavalink.youtube.track.format.StreamFormat;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static java.util.Map.entry;

public final class YoutubeVideoFormats {

    // `fits` is false when no picture the room can be sent as it is fits each viewer's share of the bandwidth. A muxed
    // choice's picture carries its own sound, so `audio` is the same format.
    public record Choice(StreamFormat video, int videoHeight, StreamFormat audio, boolean fits) {
        public boolean muxed() {
            return video == audio;
        }
    }

    // The pictures a choice is made among and the sound beside them. A null sound means each picture carries its own.
    private record Offer(List<StreamFormat> pictures, StreamFormat sound) {
        StreamFormat soundOf(StreamFormat picture) {
            return sound == null ? picture : sound;
        }
    }

    static final Map<Integer, Integer> HEIGHTS = Map.ofEntries(
            entry(160, 144), entry(133, 240), entry(134, 360), entry(135, 480), entry(212, 480),
            entry(136, 720), entry(298, 720), entry(137, 1080), entry(299, 1080), entry(264, 1440),
            entry(266, 2160), entry(18, 360), entry(22, 720),
            entry(304, 1440), entry(305, 2160),
            entry(278, 144), entry(242, 240), entry(243, 360), entry(244, 480), entry(245, 480),
            entry(246, 480), entry(247, 720), entry(302, 720), entry(248, 1080), entry(303, 1080),
            entry(271, 1440), entry(308, 1440), entry(313, 2160), entry(315, 2160), entry(272, 2160),
            entry(394, 144), entry(395, 240), entry(396, 360), entry(397, 480), entry(398, 720),
            entry(399, 1080), entry(400, 1440), entry(401, 2160),
            entry(694, 144), entry(695, 240), entry(696, 360), entry(697, 480), entry(698, 720), entry(699, 1080),
            entry(700, 1440), entry(701, 2160));

    private YoutubeVideoFormats() {}

    public static Optional<StreamFormat> chooseSound(List<StreamFormat> formats, boolean surround,
                                                     YoutubeAudioTracks.Track track) {
        List<StreamFormat> sounds = formats.stream().filter(YoutubeVideoFormats::isSound).toList();
        Comparator<StreamFormat> soundOrder = Comparator.comparing(StreamFormat::isDrc)
                .thenComparing(f -> surround ? f.getAudioChannels() < 6 : f.getAudioChannels() > 2)
                .thenComparing(Comparator.comparingLong(StreamFormat::getBitrate).reversed());
        if (track != null) {
            return sounds.stream().filter(f -> YoutubeAudioTracks.carries(f, track)).min(soundOrder);
        }
        boolean anyDefault = sounds.stream().anyMatch(StreamFormat::isDefaultAudioTrack);
        return sounds.stream()
                .filter(f -> !anyDefault || f.isDefaultAudioTrack())
                .min(soundOrder);
    }

    // The tallest picture within the displays' height that fits each share and plays smoothly for all, smallest codec
    // first (AV1, VP9, H.264); else the tallest all decode; else the smallest, to convert.
    public static Optional<Choice> choose(List<StreamFormat> formats, int targetHeight, boolean surround,
                                          YoutubeAudioTracks.Track track, PictureRoom room) {
        Optional<Offer> offer = offer(formats, surround, track);
        if (offer.isEmpty()) return Optional.empty();
        List<StreamFormat> passing = offer.get().pictures().stream()
                .filter(f -> room.passable().contains(codecOf(f))).toList();
        if (passing.isEmpty()) return choose(formats, targetHeight, surround, track);
        boolean anyUnder = passing.stream().anyMatch(f -> heightOf(f) <= targetHeight);
        List<StreamFormat> under = passing.stream().filter(f -> !anyUnder || heightOf(f) <= targetHeight).toList();
        Comparator<StreamFormat> smallestCodec = Comparator.comparingInt(YoutubeVideoFormats::codecPreference)
                .thenComparingLong(YoutubeVideoFormats::bitrateOrMost);
        List<StreamFormat> fitting = under.stream().filter(f -> fits(f, room.maxBitsPerSecond())).toList();
        List<StreamFormat> smooth = fitting.stream().filter(f -> playsSmoothly(f, room.smooth())).toList();
        if (!fitting.isEmpty()) {
            StreamFormat video = (smooth.isEmpty() ? fitting : smooth).stream()
                    .min(Comparator.comparingInt(YoutubeVideoFormats::heightOf).reversed().thenComparing(smallestCodec))
                    .orElseThrow();
            return Optional.of(new Choice(video, heightOf(video), offer.get().soundOf(video), true));
        }
        StreamFormat smallest = under.stream()
                .min(Comparator.comparingLong(YoutubeVideoFormats::bitrateOrMost).thenComparing(smallestCodec))
                .orElseThrow();
        return Optional.of(new Choice(smallest, heightOf(smallest), offer.get().soundOf(smallest), false));
    }

    private static boolean playsSmoothly(StreamFormat format, PictureRoom.Smooth smooth) {
        int height = heightOf(format);
        return smooth.plays(codecOf(format), PictureSize.sixteenByNineWidth(height), height, frameRateOf(format));
    }

    private static boolean fits(StreamFormat format, long maxBits) {
        return maxBits <= 0 || format.getBitrate() <= 0 || format.getBitrate() <= maxBits;
    }

    private static int codecPreference(StreamFormat format) {
        return switch (codecOf(format)) {
            case AV1 -> 0;
            case VP9 -> 1;
            default -> 2;
        };
    }

    public static VideoCodec codecOf(StreamFormat format) {
        VideoCodec codec = VideoCodec.ofCodecs(codecsOf(format));
        return codec == null ? VideoCodec.H264 : codec;
    }

    public static Optional<Choice> choose(List<StreamFormat> formats, int targetHeight, boolean surround,
                                          YoutubeAudioTracks.Track track) {
        Optional<Offer> offer = offer(formats, surround, track);
        if (offer.isEmpty()) return Optional.empty();
        List<StreamFormat> pictures = offer.get().pictures();
        boolean anyFits = pictures.stream().anyMatch(f -> heightOf(f) <= targetHeight);
        Comparator<StreamFormat> byHeight = anyFits
                ? Comparator.comparingInt(YoutubeVideoFormats::heightOf).reversed()
                : Comparator.comparingInt(YoutubeVideoFormats::heightOf);
        StreamFormat video = pictures.stream()
                .filter(f -> !anyFits || heightOf(f) <= targetHeight)
                .min(byHeight.thenComparingInt(f -> codecOf(f).ordinal())
                        .thenComparingLong(YoutubeVideoFormats::bitrateOrMost))
                .orElseThrow();
        return Optional.of(new Choice(video, heightOf(video), offer.get().soundOf(video), true));
    }

    // Picture-only formats beside the best sound-only one. Where a video offers no such pair and its original sound
    // is wanted, its pictures that carry their sound (itag 18) instead.
    private static Optional<Offer> offer(List<StreamFormat> formats, boolean surround, YoutubeAudioTracks.Track track) {
        Optional<StreamFormat> sound = chooseSound(formats, surround, track);
        List<StreamFormat> pictures = formats.stream().filter(YoutubeVideoFormats::isPicture).toList();
        if (sound.isPresent() && !pictures.isEmpty()) return Optional.of(new Offer(pictures, sound.get()));
        if (track != null && !track.original()) return Optional.empty();
        List<StreamFormat> muxed = formats.stream().filter(YoutubeVideoFormats::isMuxed).toList();
        return muxed.isEmpty() ? Optional.empty() : Optional.of(new Offer(muxed, null));
    }

    private static final Set<Integer> SIXTY_FPS = Set.of(298, 299, 302, 303, 304, 305, 308, 315,
            694, 695, 696, 697, 698, 699, 700, 701);

    public static YoutubeStreams.PictureFormat pictureFormat(StreamFormat format) {
        return new YoutubeStreams.PictureFormat(codecsOf(format), Math.max(0, format.getBitrate()),
                frameRateOf(format));
    }

    static double frameRateOf(StreamFormat format) {
        if (SIXTY_FPS.contains(format.getItag())) return 60;
        return av1FrameRate(codecsOf(format), heightOf(format));
    }

    // AV1's pixels a second by level index (AV1 spec, annex A), 0 where the index names no level.
    private static final long[] AV1_DISPLAY_RATE = {4_423_680L, 8_363_520L, 0, 0, 19_975_680L, 31_950_720L, 0, 0,
            70_778_880L, 141_557_760L, 0, 0, 267_386_880L, 534_773_760L, 1_069_547_520L, 1_069_547_520L,
            1_069_547_520L, 2_139_095_040L, 4_278_190_080L, 4_278_190_080L};

    // AV1 gives 30 and 60 a second one itag; the level in its codec string holds the rate (av01.0.09M.08: 1080p60).
    static double av1FrameRate(String codecs, int height) {
        if (!codecs.startsWith("av01.") || height <= 0) return 30;
        int dot = codecs.indexOf('.', 5);
        if (dot < 0 || codecs.length() < dot + 3) return 30;
        int level;
        try {
            level = Integer.parseInt(codecs.substring(dot + 1, dot + 3));
        } catch (NumberFormatException e) {
            return 30;
        }
        if (level < 0 || level >= AV1_DISPLAY_RATE.length || AV1_DISPLAY_RATE[level] == 0) return 30;
        long pixels = (long) PictureSize.sixteenByNineWidth(height) * height;
        int smooth = lowestLevelFor(pixels, 50);
        // Where the level that holds 30 a second is also the one that holds 60, the level says nothing.
        if (smooth == lowestLevelFor(pixels, 30)) return 30;
        return level >= smooth ? 60 : 30;
    }

    private static int lowestLevelFor(long pixels, int framesPerSecond) {
        for (int i = 0; i < AV1_DISPLAY_RATE.length; i++) {
            if (AV1_DISPLAY_RATE[i] != 0 && AV1_DISPLAY_RATE[i] / (double) pixels >= framesPerSecond) return i;
        }
        return AV1_DISPLAY_RATE.length;
    }

    static int heightOf(StreamFormat format) {
        return HEIGHTS.getOrDefault(format.getItag(), 0);
    }

    // What YouTube sends that is passed or copied: H.264 in MP4, VP9 profile 0 in WebM, 8-bit AV1 in MP4, one codec.
    static boolean isPicture(StreamFormat format) {
        if (!hasLength(format) || heightOf(format) == 0) return false;
        String codecs = codecsOf(format);
        if (codecs.indexOf(',') >= 0) return false;
        VideoCodec codec = VideoCodec.ofCodecs(codecs);
        if (codec == null) return false;
        boolean mp4 = mimeOf(format).equals("video/mp4");
        return switch (codec) {
            case H264 -> mp4 && codecs.startsWith("avc1.");
            case VP9 -> mimeOf(format).equals("video/webm") && (codecs.equals("vp9") || codecs.startsWith("vp09.00."));
            case AV1 -> mp4 && av1EightBit(codecs);
            case HEVC -> false;
        };
    }

    // av01.<profile>.<level><tier>.<bit depth>: av01.0.09M.08 is 8-bit.
    private static boolean av1EightBit(String codecs) {
        String[] parts = codecs.split("\\.");
        return parts.length >= 4 && parts[3].equals("08");
    }

    // H.264 and AAC in one MP4, as itag 18 is; it states no length, which the first ranged answer gives.
    static boolean isMuxed(StreamFormat format) {
        if (heightOf(format) == 0 || !mimeOf(format).equals("video/mp4")) return false;
        String codecs = codecsOf(format);
        int comma = codecs.indexOf(',');
        return comma > 0 && codecs.startsWith("avc1.") && codecs.indexOf(',', comma + 1) < 0
                && codecs.substring(comma + 1).strip().startsWith("mp4a.");
    }

    static boolean isSound(StreamFormat format) {
        if (!hasLength(format)) return false;
        String mime = mimeOf(format);
        String codec = codecsOf(format);
        return mime.equals("audio/mp4") && codec.startsWith("mp4a.")
                || mime.equals("audio/webm") && codec.equals("opus");
    }

    private static boolean hasLength(StreamFormat format) {
        long length = format.getContentLength();
        return length > 0 && length != Units.CONTENT_LENGTH_UNKNOWN;
    }

    private static long bitrateOrMost(StreamFormat format) {
        long bitrate = format.getBitrate();
        return bitrate < 0 ? Long.MAX_VALUE : bitrate;
    }

    private static String mimeOf(StreamFormat format) {
        return format.getType().getMimeType().toLowerCase(Locale.ROOT);
    }

    private static String codecsOf(StreamFormat format) {
        String codecs = format.getType().getParameter("codecs");
        return codecs == null ? "" : codecs.strip().toLowerCase(Locale.ROOT);
    }
}
