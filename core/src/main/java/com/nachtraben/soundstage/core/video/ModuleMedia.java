package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.ColorInfo;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.ContainerReader;
import dev.armadeus.armaweave.media.container.MediaInfo;
import dev.armadeus.armaweave.media.container.MediaTrack;
import dev.armadeus.armaweave.media.container.Mp4Demuxer;
import dev.armadeus.armaweave.media.container.Probe;
import dev.armadeus.armaweave.media.container.WebmDemuxer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Locale;
import java.util.function.Predicate;

// A file as the media module reads it, and the same facts in the form the rest of the mod uses: MP4, WebM and
// Matroska, WAVE and MPEG-TS in Java, and any other container through FFmpeg's reader when the server has one.
public record ModuleMedia(MediaInfo info, MediaProbe probe) {

    public static boolean reads(byte[] head) {
        return head.length >= 12 && (Mp4Demuxer.looksLikeMp4(head) || WebmDemuxer.looksLikeWebm(head));
    }

    // Null when the module's demuxers don't read this container, IOException when the file is broken. FLAC, WAV and
    // Ogg Opus files of more than two channels are read here too, so they mix and tap as a film's sound does.
    public static ModuleMedia read(ByteSource source) throws IOException {
        byte[] head = source.read(0, 12);
        if (!reads(head)) {
            SoundFileDemuxer sound = SoundFileDemuxer.looksLike(head) ? SoundFileDemuxer.open(source) : null;
            if (sound == null) return null;
            MediaInfo info = MediaInfo.of("sound", sound.durationNanos(), sound.tracks());
            return new ModuleMedia(info, probe(info, source.length()));
        }
        MatroskaHeader.check(source);
        MediaInfo info = Probe.read(source);
        return new ModuleMedia(info, probe(info, source.length()));
    }

    // Any other container: WAVE and MPEG-TS in Java, the rest through `others`, FFmpeg's reader when the server has
    // one. Null when nothing reads it.
    public static ModuleMedia readOther(ByteSource source, ContainerReader others) {
        try {
            MatroskaHeader.check(source);
            MediaInfo info = Probe.read(source, others);
            return new ModuleMedia(info, probe(info, source.length()));
        } catch (IOException unread) {
            return null;
        }
    }

    // Whether the module carries a run playing this sound track (its index in the file), or no sound at all.
    public boolean carries(MediaProbe.Sound sound) {
        if (sound == null) return true;
        MediaTrack track = track(sound.index());
        return track != null && ModuleSoundFormats.reads(track);
    }

    // The track a run decodes: the 5.1 track when a receiver wants it and this server decodes it, else the chosen
    // sound. A sound this server has no decoder for plays as silence (-1); the caller tells the receiver why.
    public int runSound(MediaProbe chosen, boolean surround, Predicate<MediaTrack> decodable) {
        Optional<MediaProbe.Sound> five = surround ? chosen.surroundSound() : Optional.empty();
        if (five.isPresent() && carries(five.get()) && decodable.test(track(five.get().index()))) {
            return five.get().index();
        }
        MediaProbe.Sound played = chosen.sound().orElse(null);
        if (played == null || !carries(played) || !decodable.test(track(played.index()))) return -1;
        return played.index();
    }

    // True when the film lists sound its reader cannot read and has no other sound to play instead.
    public boolean soundUnread() {
        if (!probe.sounds().isEmpty()) return false;
        for (MediaTrack t : info.tracks()) {
            if (t.isAudio() && !t.playable()) return true;
        }
        return false;
    }

    public MediaTrack track(int index) {
        List<MediaTrack> tracks = info.tracks();
        return index >= 0 && index < tracks.size() ? tracks.get(index) : null;
    }

    public MediaTrack video() {
        return info.firstVideo();
    }

    static MediaProbe probe(MediaInfo info, long fileBytes) {
        List<MediaProbe.Sound> sounds = new ArrayList<>();
        List<MediaProbe.Subtitle> subtitles = new ArrayList<>();
        MediaTrack video = null;
        List<MediaTrack> tracks = info.tracks();
        for (int i = 0; i < tracks.size(); i++) {
            MediaTrack t = tracks.get(i);
            // A track the container lists but its reader cannot read has no samples: nothing is offered from it.
            if (!t.playable()) continue;
            // The picture a run plays: the first video track the demuxer would play, as it picks it.
            if (t.isVideo() && video == null) {
                video = t;
            } else if (t.isAudio()) {
                sounds.add(new MediaProbe.Sound(i, t.channels, language(t), t.defaultTrack, title(t),
                        "commentary".equals(t.kind), t.kind.startsWith("description")));
            } else if (t.isText() || "text".equals(t.handler) || "sbtl".equals(t.handler) || "subt".equals(t.handler)) {
                subtitles.add(new MediaProbe.Subtitle(i, subtitleCodec(t), language(t), t.defaultTrack, t.forced,
                        title(t)));
            }
        }
        long millis = info.durationNanos() > 0 ? info.durationNanos() / 1_000_000 : MediaProbe.UNKNOWN_DURATION;
        boolean audio = !sounds.isEmpty();
        if (video == null) {
            return new MediaProbe(millis, audio, false, 0, 0, sounds, VideoColour.UNSTATED, subtitles, 0, null,
                    MediaProbe.VideoFormat.UNKNOWN);
        }
        MediaProbe.VideoFormat format = new MediaProbe.VideoFormat(codecName(video.codecId), pixelFormat(video),
                bitsPerSecond(video, info.durationNanos(), fileBytes), bFrames(video));
        return new MediaProbe(millis, audio, true, Math.max(0, video.height), video.frameRate(), sounds,
                colour(video.color), subtitles, Math.max(0, video.width), null, format);
    }

    static String codecName(Codec codec) {
        return switch (codec) {
            case AVC -> "h264";
            case HEVC -> "hevc";
            case AV1 -> "av1";
            case VP9 -> "vp9";
            case VP8 -> "vp8";
            default -> null;
        };
    }

    // ffmpeg's pixel format name, from the codec string's profile and the bit depth; null when the profile leaves
    // the chroma layout open, which the pass rules then refuse.
    static String pixelFormat(MediaTrack t) {
        String chroma = chroma(t.codecId, t.codec);
        if (chroma == null) return null;
        int depth = t.bitDepth > 0 ? t.bitDepth : 8;
        if (depth == 8) {
            boolean full = t.color != null && t.color.range() == 2;
            return full && chroma.equals("420") && t.codecId == Codec.AVC ? "yuvj420p" : "yuv" + chroma + "p";
        }
        return "yuv" + chroma + "p" + depth + "le";
    }

    static String chroma(Codec codec, String text) {
        String[] parts = text == null ? new String[0] : text.split("\\.");
        switch (codec) {
            case AVC -> {
                int profile = parts.length > 1 && parts[1].length() >= 2 ? hex(parts[1].substring(0, 2)) : -1;
                return profile == 122 ? "422" : profile == 244 || profile == 44 ? "444" : profile < 0 ? null : "420";
            }
            case HEVC -> {
                int profile = parts.length > 1 ? number(parts[1].replaceAll("^[A-Ca-c]", "")) : -1;
                return profile >= 1 && profile <= 3 ? "420" : null;
            }
            case AV1 -> {
                int profile = parts.length > 1 ? number(parts[1]) : -1;
                return profile == 0 ? "420" : profile == 1 ? "444" : null;
            }
            case VP9 -> {
                int profile = parts.length > 1 ? number(parts[1]) : -1;
                return profile == 0 || profile == 2 ? "420" : null;
            }
            case VP8 -> {
                return "420";
            }
            default -> {
                return null;
            }
        }
    }

    static VideoColour colour(ColorInfo c) {
        if (c == null) return VideoColour.UNSTATED;
        return new VideoColour(transfer(c.transfer()), primaries(c.primaries()), matrix(c.matrix()), range(c.range()),
                VideoColour.NO_DOLBY_VISION, -1);
    }

    private static String transfer(int code) {
        return switch (code) {
            case 1 -> "bt709";
            case 6 -> "smpte170m";
            case 13 -> "iec61966-2-1";
            case 14 -> "bt2020-10";
            case 15 -> "bt2020-12";
            case 16 -> "smpte2084";
            case 18 -> "arib-std-b67";
            default -> null;
        };
    }

    private static String primaries(int code) {
        return switch (code) {
            case 1 -> "bt709";
            case 5 -> "bt470bg";
            case 6 -> "smpte170m";
            case 9 -> "bt2020";
            case 11 -> "smpte431";
            case 12 -> "smpte432";
            default -> null;
        };
    }

    private static String matrix(int code) {
        return switch (code) {
            case 0 -> "gbr";
            case 1 -> "bt709";
            case 5 -> "bt470bg";
            case 6 -> "smpte170m";
            case 9 -> "bt2020nc";
            case 10 -> "bt2020c";
            default -> null;
        };
    }

    private static String range(int code) {
        return code == 1 ? "tv" : code == 2 ? "pc" : null;
    }

    private static String language(MediaTrack t) {
        String language = t.language == null ? "" : t.language.trim();
        return language.isEmpty() || language.equalsIgnoreCase("und") ? null : language;
    }

    private static String title(MediaTrack t) {
        return t.name == null || t.name.isBlank() ? null : t.name;
    }

    private static String subtitleCodec(MediaTrack t) {
        return switch (t.codecId) {
            case SUBRIP -> "subrip";
            case ASS -> "ass";
            case WEBVTT -> "webvtt";
            case TX3G -> "mov_text";
            case TTML -> "ttml";
            case CEA608 -> "eia_608";
            default -> switch (t.codec == null ? "" : t.codec) {
                case "S_HDMV/PGS" -> "hdmv_pgs_subtitle";
                case "S_VOBSUB" -> "dvd_subtitle";
                default -> t.codec == null ? null : t.codec.toLowerCase(Locale.ROOT);
            };
        };
    }

    // The track's own rate over the time its rows cover when its sample table is here, else the file's: a live
    // stream's rows begin at its live start, far from its timeline's zero.
    private static long bitsPerSecond(MediaTrack t, long durationNanos, long fileBytes) {
        int from = t.first(), n = t.count;
        long nanos = t.durationNanos() > 0 ? t.durationNanos() : durationNanos;
        long bytes = 0;
        if (n > from) {
            for (int i = from; i < n; i++) bytes += t.sizeAt(i);
            long rows = Math.round((t.dtsAt(n - 1) - t.dtsAt(from)) * 1e9 / t.timescale) + t.durationNanos(n - 1);
            if (rows > 0) nanos = rows;
        } else {
            bytes = fileBytes;
        }
        if (nanos <= 0) return 0;
        long bits = bytes <= 0 ? 0 : (long) (bytes * 8.0 * 1e9 / nanos);
        return bits < MediaProbe.LEAST_PLAUSIBLE_BITS ? 0 : bits;
    }

    private static int bFrames(MediaTrack t) {
        int from = t.first(), n = t.count;
        if (n <= from) return -1;
        int cts = t.ctsAt(from);
        for (int i = from + 1; i < n; i++) {
            if (t.ctsAt(i) != cts) return 1;
        }
        return 0;
    }

    private static int hex(String text) {
        try {
            return Integer.parseInt(text, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
