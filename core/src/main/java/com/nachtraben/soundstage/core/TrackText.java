package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;

// A track's own text as the mod shows and keeps it: a file's tags can hold tens of thousands of characters.
public final class TrackText {

    public static final int MAX_TEXT = 256;
    // A track saved with its receiver; long addresses fit, and the saved string stays far below its 65,535-byte limit.
    public static final int MAX_SAVED = 16_384;

    private TrackText() {}

    public static String title(AudioTrackInfo info) {
        return clip(info == null ? null : info.title);
    }

    public static String artist(AudioTrackInfo info) {
        return clip(info == null ? null : info.author);
    }

    public static String clip(String text) {
        if (text == null) return "";
        if (text.length() <= MAX_TEXT) return text;
        int end = Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
        return text.substring(0, end);
    }

    public static boolean saved(String encoded) {
        return encoded != null && encoded.length() <= MAX_SAVED;
    }
}
