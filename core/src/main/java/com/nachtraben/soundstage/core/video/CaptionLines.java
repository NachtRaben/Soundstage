package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A caption's paragraphs with their sound tags marked, in the game font's units; the page wraps and measures them
// in the font that draws them.
public final class CaptionLines {
    public static final float EM_UNITS = 9f;
    public static final float LINE_UNITS = 12f;
    public static final float PAD_UNITS = 3f;
    public static final float WINDOW_UNITS = 2f;
    public static final float DIM_ALPHA = 0.6f;
    // A cue is set no smaller than half size to fit the style's lines; past that its newest lines are kept.
    public static final int MIN_TENTHS = 5;
    public static final int FULL_TENTHS = 10;

    // Brackets anywhere; parentheses only at a line's start or end, since mid-sentence they are often speech.
    private static final Pattern SOUND_TAG =
            Pattern.compile("\\[[^\\]\\n]*\\]|^\\s*\\([^)\\n]*\\)|\\([^)\\n]*\\)\\s*$");

    public record Run(String text, boolean tag) {
    }

    // One of the cue's own lines, which the page may wrap into several; an empty one keeps a blank line.
    public record Line(List<Run> runs) {
        public String text() {
            StringBuilder out = new StringBuilder();
            for (Run run : runs) out.append(run.text());
            return out.toString();
        }
    }

    private CaptionLines() {
    }

    public static String visibleText(String text, CaptionStyle.SoundTags tags) {
        if (text == null) return "";
        String plain = text.replace('\t', ' ').replace("\r", "");
        if (tags != CaptionStyle.SoundTags.HIDE) return plain;
        List<String> kept = new ArrayList<>();
        for (String paragraph : plain.split("\n", -1)) {
            String without = SOUND_TAG.matcher(paragraph).replaceAll("").replaceAll(" {2,}", " ").strip();
            if (!without.isEmpty()) kept.add(without);
        }
        return String.join("\n", kept);
    }

    public static List<Line> paragraphs(String text, CaptionStyle style) {
        String visible = visibleText(text, style.soundTags());
        if (visible.isEmpty()) return List.of();
        List<Line> lines = new ArrayList<>();
        for (String paragraph : visible.split("\n", -1)) {
            boolean[] tag = new boolean[paragraph.length()];
            if (style.soundTags() == CaptionStyle.SoundTags.DIM) {
                Matcher m = SOUND_TAG.matcher(paragraph);
                while (m.find()) Arrays.fill(tag, m.start(), m.end(), true);
            }
            lines.add(new Line(runs(paragraph, tag, 0, paragraph.length())));
        }
        return List.copyOf(lines);
    }

    // The size to try next, in tenths, once the page has laid the cue out at this one: a tenth smaller while it stands
    // taller than the style's lines allow, down to half size. Equal to tenths when the cue is settled.
    public static int nextTenths(int tenths, float laidOutHeight, float allowedHeight) {
        return laidOutHeight > allowedHeight + 0.5f && tenths > MIN_TENTHS ? tenths - 1 : tenths;
    }

    private static List<Run> runs(String paragraph, boolean[] tag, int start, int end) {
        while (end > start && Character.isWhitespace(paragraph.charAt(end - 1))) end--;
        while (start < end && Character.isWhitespace(paragraph.charAt(start))) start++;
        List<Run> runs = new ArrayList<>();
        int from = start;
        for (int i = start + 1; i <= end; i++) {
            if (i == end || tag[i] != tag[from]) {
                runs.add(new Run(paragraph.substring(from, i), tag[from]));
                from = i;
            }
        }
        return runs;
    }
}
