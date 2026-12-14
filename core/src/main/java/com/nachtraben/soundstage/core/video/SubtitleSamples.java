package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.nio.ByteBuffer;

import java.nio.charset.StandardCharsets;
import java.util.List;

// A text subtitle sample from a demuxed file as a cue: SubRip and WebVTT text, an ASS event without its styling, and
// MP4's tx3g and boxed WebVTT samples.
public final class SubtitleSamples {

    // Matroska's ASS block: ReadOrder, Layer, Style, Name, MarginL, MarginR, MarginV, Effect, Text.
    private static final int ASS_FIELDS = 9;
    // A cue is cut to 500 characters, so a larger text sample is refused before it is read.
    public static final int MAX_SAMPLE_BYTES = 64 * 1024;

    private SubtitleSamples() {
    }

    public static final String PGS = "S_HDMV/PGS";
    public static final String VOBSUB = "S_VOBSUB";

    // The decoder for a track this mod reads, text or pictures; null otherwise. A DVD track's canvas may be the film's.
    public static CueDecoder decoder(MediaTrack track, List<MediaTrack> all, DecodeProblems problems) {
        if (reads(track.codecId)) return new Text(track.codecId);
        if (PGS.equals(track.codec)) return new PgsDecoder(problems);
        if (!VOBSUB.equals(track.codec)) return null;
        for (MediaTrack video : all) {
            if (video.isVideo()) return VobSubDecoder.of(track.config, video.width, video.height, problems);
        }
        return VobSubDecoder.of(track.config, 0, 0, problems);
    }

    private record Text(Codec codec) implements CueDecoder {
        @Override
        public int maxSampleBytes() {
            return MAX_SAMPLE_BYTES;
        }

        @Override
        public SubtitleCue decode(byte[] data, long startMs, long endMs) {
            return cue(codec, data, startMs, endMs);
        }

        @Override
        public void reset() {
        }

        @Override
        public long pixels() {
            return 0;
        }

        @Override
        public long allocated() {
            return 0;
        }

        @Override
        public boolean refused() {
            return false;
        }
    }

    public static boolean reads(Codec codec) {
        return codec == Codec.SUBRIP || codec == Codec.ASS || codec == Codec.WEBVTT || codec == Codec.TX3G;
    }

    // Null when the sample shows nothing: an empty or styling-only event, or the gap between two cues.
    public static SubtitleCue cue(Codec codec, byte[] data, long startMs, long endMs) {
        if (data == null || data.length == 0) return null;
        return switch (codec) {
            case SUBRIP -> CueParser.cue(startMs, endMs, utf8(data, 0, data.length), false);
            case ASS -> CueParser.cue(startMs, endMs, assText(utf8(data, 0, data.length)), false);
            case WEBVTT -> CueParser.cue(startMs, endMs, boxed(data) ? vttPayload(data) : utf8(data, 0, data.length),
                    true);
            case TX3G -> CueParser.cue(startMs, endMs, tx3g(data), false);
            default -> null;
        };
    }

    // Every brace block goes, tags or a note; a drawing (from
    // \\p1 to \\p0) is vector commands, not text, so it goes too.
    static String assText(String event) {
        String[] fields = event.split(",", ASS_FIELDS);
        String text = fields.length == ASS_FIELDS ? fields[ASS_FIELDS - 1] : event;
        StringBuilder shown = new StringBuilder(text.length());
        boolean drawing = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int end = c == '{' ? text.indexOf('}', i) : -1;
            if (end > i) {
                drawing = drawingAfter(text, i + 1, end, drawing);
                i = end;
            } else if (!drawing) {
                shown.append(c);
            }
        }
        return shown.toString().replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
    }

    private static boolean drawingAfter(String text, int from, int to, boolean drawing) {
        for (int at = text.indexOf("\\p", from); at >= 0 && at < to; at = text.indexOf("\\p", at + 2)) {
            int scale = 0;
            int digit = at + 2;
            while (digit < to && Character.isDigit(text.charAt(digit))) scale = scale * 10 + text.charAt(digit++) - '0';
            if (digit > at + 2) drawing = scale > 0;
        }
        return drawing;
    }

    // A 16-bit length, then the text in UTF-8, or UTF-16 after its byte order mark; style boxes follow it.
    static String tx3g(byte[] data) {
        if (data.length < 2) return "";
        int length = Math.min(((data[0] & 0xff) << 8) | (data[1] & 0xff), data.length - 2);
        if (length >= 2 && (data[2] & 0xff) == 0xfe && (data[3] & 0xff) == 0xff) {
            return new String(data, 4, length - 2, StandardCharsets.UTF_16BE);
        }
        return utf8(data, 2, length);
    }

    // MP4's wvtt samples are boxes: a vttc cue holds its text in payl; vtte marks a gap.
    private static boolean boxed(byte[] data) {
        if (data.length < 8) return false;
        String type = new String(data, 4, 4, StandardCharsets.US_ASCII);
        return type.equals("vttc") || type.equals("vtte") || type.equals("vtta");
    }

    static String vttPayload(byte[] data) {
        StringBuilder text = new StringBuilder();
        ByteBuffer in = ByteBuffer.wrap(data);
        while (in.remaining() >= 8) {
            int at = in.position();
            int size = in.getInt();
            String type = new String(data, at + 4, 4, StandardCharsets.US_ASCII);
            if (size < 8 || size > in.remaining() + 4) break;
            if (type.equals("vttc")) {
                in.position(at + 8);
                continue;
            }
            if (type.equals("payl")) {
                if (!text.isEmpty()) text.append('\n');
                text.append(utf8(data, at + 8, size - 8));
            }
            in.position(at + size);
        }
        return text.toString();
    }

    private static String utf8(byte[] data, int from, int length) {
        int end = from + Math.max(0, length);
        while (end > from && data[end - 1] == 0) end--;
        return new String(data, from, end - from, StandardCharsets.UTF_8);
    }
}
