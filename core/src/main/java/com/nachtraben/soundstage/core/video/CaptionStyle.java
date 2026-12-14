package com.nachtraben.soundstage.core.video;

import java.util.List;
import java.util.Locale;

public record CaptionStyle(String font, int size, int textRgb, int textOpacity, Edge edge, int boxRgb, int boxOpacity,
                           int windowRgb, int windowOpacity, Position position, int lines, SoundTags soundTags,
                           boolean fade) {

    public enum Edge { NONE, OUTLINE, SHADOW, RAISED, DEPRESSED }

    public enum Position { FOOT, INSIDE, TOP }

    public enum SoundTags { SHOW, DIM, HIDE }

    public static final String NOTO_SANS = "noto_sans";
    public static final String ATKINSON = "atkinson_hyperlegible";
    public static final String NOTO_SERIF = "noto_serif";
    public static final String NOTO_SANS_MONO = "noto_sans_mono";
    public static final List<String> FONTS = List.of(NOTO_SANS, ATKINSON, NOTO_SERIF, NOTO_SANS_MONO);

    public static final List<Integer> COLOURS = List.of(0xFFFFFF, 0xFFD400, 0x3CE05A, 0x2EE6F0, 0x4A7BFF, 0xFF4FD8,
            0xFF4A4A, 0x000000);

    public static final int MIN_SIZE = 50, MAX_SIZE = 300;
    public static final int MIN_TEXT_OPACITY = 25;
    public static final int SMALL = 78, MEDIUM = 100, LARGE = 140;

    public static final CaptionStyle TODAY = new CaptionStyle(NOTO_SANS, MEDIUM, 0xFFFFFF, 100, Edge.NONE, 0x000000, 75,
            0x000000, 0, Position.FOOT, 3, SoundTags.SHOW, false);

    public enum Look {
        TODAY(CaptionStyle.TODAY),
        YOUTUBE(CaptionStyle.TODAY.withLines(2)),
        CINEMA(CaptionStyle.TODAY.withFont(ATKINSON).withTextRgb(0xFFD400).withBoxOpacity(0).withEdge(Edge.OUTLINE)),
        HIGH_CONTRAST(CaptionStyle.TODAY.withFont(ATKINSON).withSize(120).withBoxOpacity(100)),
        LARGE_PRINT(CaptionStyle.TODAY.withFont(ATKINSON).withSize(170)),
        MINIMAL(CaptionStyle.TODAY.withBoxOpacity(0).withEdge(Edge.SHADOW).withSoundTags(SoundTags.HIDE).withLines(2));

        private final CaptionStyle style;

        Look(CaptionStyle style) {
            this.style = style;
        }

        public CaptionStyle style() {
            return style;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public CaptionStyle {
        font = font != null && FONTS.contains(font) ? font : NOTO_SANS;
        size = clamp(size, MIN_SIZE, MAX_SIZE);
        textRgb &= 0xFFFFFF;
        textOpacity = clamp(textOpacity, MIN_TEXT_OPACITY, 100);
        edge = edge == null ? Edge.NONE : edge;
        boxRgb &= 0xFFFFFF;
        boxOpacity = clamp(boxOpacity, 0, 100);
        windowRgb &= 0xFFFFFF;
        windowOpacity = clamp(windowOpacity, 0, 100);
        position = position == null ? Position.FOOT : position;
        lines = clamp(lines, 1, 3);
        soundTags = soundTags == null ? SoundTags.SHOW : soundTags;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // The ready look these settings are exactly, or null when the player has made their own.
    public Look look() {
        for (Look look : Look.values()) if (look.style.equals(this)) return look;
        return null;
    }

    public static int alpha(int opacity) {
        return Math.round(opacity * 255f / 100f);
    }

    public int textArgb() {
        return alpha(textOpacity) << 24 | textRgb;
    }

    public int boxArgb() {
        return alpha(boxOpacity) << 24 | boxRgb;
    }

    public int windowArgb() {
        return alpha(windowOpacity) << 24 | windowRgb;
    }

    // Lines a picture's height holds at this size: 100% is 14, as the medium size always was.
    public double linesPerPicture() {
        return 14.0 * MEDIUM / size;
    }

    public static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    public static int parseHex(String text, int fallback) {
        if (text == null) return fallback;
        String s = text.strip();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return fallback;
        try {
            return Integer.parseInt(s, 16);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public CaptionStyle withFont(String font) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withSize(int size) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withTextRgb(int textRgb) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withTextOpacity(int textOpacity) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withEdge(Edge edge) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withBoxRgb(int boxRgb) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withBoxOpacity(int boxOpacity) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withWindowRgb(int windowRgb) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withWindowOpacity(int windowOpacity) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withPosition(Position position) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withLines(int lines) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withSoundTags(SoundTags soundTags) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }

    public CaptionStyle withFade(boolean fade) {
        return new CaptionStyle(font, size, textRgb, textOpacity, edge, boxRgb, boxOpacity, windowRgb, windowOpacity,
                position, lines, soundTags, fade);
    }
}
