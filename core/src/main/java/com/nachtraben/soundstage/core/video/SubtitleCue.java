package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

// A cue is text, or a picture with empty text; both travel the same way from a track to a viewer.
public record SubtitleCue(long startMs, long endMs, String text, List<Reveal> reveals, SubtitlePicture picture) {

    public static final int MAX_REVEALS = 64;

    public record Reveal(long atMillis, int length) {}

    public SubtitleCue {
        text = text == null ? "" : text;
        reveals = reveals == null || picture != null ? List.of()
                : List.copyOf(reveals.size() > MAX_REVEALS ? reveals.subList(0, MAX_REVEALS) : reveals);
    }

    public SubtitleCue(long startMs, long endMs, String text, List<Reveal> reveals) {
        this(startMs, endMs, text, reveals, null);
    }

    public SubtitleCue(long startMs, long endMs, String text) {
        this(startMs, endMs, text, List.of());
    }

    public static SubtitleCue picture(long startMs, long endMs, SubtitlePicture picture) {
        return new SubtitleCue(startMs, endMs, "", List.of(), picture);
    }

    public boolean isPicture() {
        return picture != null;
    }

    // Two cues with the same key are the same cue read twice: the text, or the picture's digest, at one start.
    // A number, so a reader's record of what it has read holds no second copy of the text.
    public long key() {
        long content = picture == null ? textHash(text) : ~picture.digest();
        return mix(content + mix(startMs));
    }

    private static long textHash(String text) {
        long hash = 0xCBF29CE484222325L;
        for (int i = 0; i < text.length(); i++) {
            hash ^= text.charAt(i);
            hash *= 0x100000001B3L;
        }
        return hash;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public boolean containsMillis(long timeMs) {
        return timeMs >= startMs && timeMs < endMs;
    }

    public String visibleText(long timeMs) {
        if (reveals.isEmpty()) return text;
        int length = reveals.get(0).length();
        for (Reveal reveal : reveals) {
            if (reveal.atMillis() <= timeMs) length = Math.max(length, reveal.length());
        }
        return text.substring(0, Math.max(0, Math.min(length, text.length()))).strip();
    }

    public SubtitleCue shifted(long offsetMillis) {
        List<Reveal> moved = new ArrayList<>(reveals.size());
        for (Reveal reveal : reveals) moved.add(new Reveal(reveal.atMillis() + offsetMillis, reveal.length()));
        SubtitlePicture shiftedPicture = picture == null || !picture.paletteOnly() ? picture
                : new SubtitlePicture(picture.canvasWidth(), picture.canvasHeight(), picture.parts(), picture.palette(),
                picture.pixelsFrom() + offsetMillis, picture.digest());
        return new SubtitleCue(startMs + offsetMillis, endMs + offsetMillis, text, moved, shiftedPicture);
    }

    public SubtitleCue mapText(UnaryOperator<String> transform) {
        if (picture != null) return this;
        String mapped = transform.apply(text);
        if (mapped == null || mapped.isEmpty()) return null;
        List<Reveal> kept = new ArrayList<>(reveals.size());
        for (Reveal reveal : reveals) {
            String shown = transform.apply(text.substring(0, Math.max(0, Math.min(reveal.length(), text.length()))));
            if (shown != null && mapped.startsWith(shown)) kept.add(new Reveal(reveal.atMillis(), shown.length()));
        }
        return new SubtitleCue(startMs, endMs, mapped, kept);
    }
}
