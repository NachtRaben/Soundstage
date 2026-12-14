package com.nachtraben.soundstage.core.video;

import java.util.Locale;

public enum VideoCodec {
    H264("H.264", "h264"),
    HEVC("HEVC", "hevc"),
    VP9("VP9", "vp9"),
    AV1("AV1", "av1");

    private final String label;
    private final String ffmpegName;

    VideoCodec(String label, String ffmpegName) {
        this.label = label;
        this.ffmpegName = ffmpegName;
    }

    public String label() {
        return label;
    }

    public String ffmpegName() {
        return ffmpegName;
    }

    // ffmpeg reads no MPEG-TS carriage for these, so a picture sent as it is travels beside the sound.
    public boolean outsideTs() {
        return this == VP9 || this == AV1;
    }

    public static VideoCodec ofFfmpeg(String name) {
        if (name == null) return null;
        String key = name.toLowerCase(Locale.ROOT);
        for (VideoCodec codec : values()) {
            if (codec.ffmpegName.equals(key)) return codec;
        }
        return null;
    }

    // The first picture codec an RFC 6381 list names ("mp4a.40.2,avc1.4D401F" is H.264), null for none known.
    public static VideoCodec ofCodecs(String codecs) {
        if (codecs == null) return null;
        int from = 0;
        while (from < codecs.length()) {
            int comma = codecs.indexOf(',', from);
            int to = comma < 0 ? codecs.length() : comma;
            VideoCodec codec = ofCodec(codecs.substring(from, to).strip().toLowerCase(Locale.ROOT));
            if (codec != null) return codec;
            from = to + 1;
        }
        return null;
    }

    private static VideoCodec ofCodec(String codec) {
        if (codec.startsWith("avc1") || codec.startsWith("avc3")) return H264;
        if (codec.startsWith("hvc1") || codec.startsWith("hev1")) return HEVC;
        if (codec.startsWith("av01")) return AV1;
        if (codec.equals("vp9") || codec.startsWith("vp09")) return VP9;
        return null;
    }

    public static VideoCodec ofOrdinal(int ordinal) {
        VideoCodec[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : H264;
    }
}
