package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CueParser {

    public static final int MAX_CUE_TEXT_LENGTH = 500;
    // Styling may outweigh the text it wraps; past this the cleaning expressions slow down on unclosed tags.
    public static final int MAX_RAW_CUE_LENGTH = 4 * MAX_CUE_TEXT_LENGTH;
    public static final int MAX_CUES = 10_000;
    public static final long MIN_CUE_MILLIS = 50;

    private static final Pattern ASS_OVERRIDE = Pattern.compile("\\{\\\\[^}]*}");
    private static final Pattern HTML_TAG = Pattern.compile("</?[a-zA-Z][^>]*>");
    private static final Pattern TIMESTAMP_TAG = Pattern.compile("<(?:(\\d+):)?(\\d{2}):(\\d{2})\\.(\\d{3})>");
    // Hours stop at nine digits, so no time overflows a long; a cue with more is malformed.
    private static final int MAX_HOUR_DIGITS = 9;
    private static final Pattern ENTITY = Pattern.compile("&(#[xX][0-9a-fA-F]{1,6}|#\\d{1,7}|[a-zA-Z]{2,8});");

    private CueParser() {
    }

    public static List<SubtitleCue> parseWebVtt(String content) {
        return parse(content, true, null);
    }

    public static List<SubtitleCue> parseSrt(String content) {
        return parse(content, false, null);
    }

    // problem hears each reason cues were skipped, once a file, as SubtitleReader reports a track's.
    public static List<SubtitleCue> parseWebVtt(String content, Consumer<String> problem) {
        return parse(content, true, problem);
    }

    public static List<SubtitleCue> parseSrt(String content, Consumer<String> problem) {
        return parse(content, false, problem);
    }

    private static List<SubtitleCue> parse(String content, boolean webVtt, Consumer<String> problem) {
        DecodeProblems problems = new DecodeProblems(problem);
        List<SubtitleCue> cues = new ArrayList<>();
        if (content == null || content.isEmpty()) return cues;
        String[] lines = content.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int i = 0;
        while (i < lines.length && cues.size() < MAX_CUES) {
            long[] timing = timing(lines[i]);
            if (timing == null) {
                i++;
                continue;
            }
            long start = timing[0];
            long end = timing[1];
            i++;
            StringBuilder text = new StringBuilder();
            while (i < lines.length && !(webVtt ? lines[i].isEmpty() : lines[i].isBlank())
                    && timing(lines[i]) == null) {
                if (text.length() > 0) text.append('\n');
                text.append(lines[i]);
                i++;
            }
            try {
                SubtitleCue cue = cue(start, end, text.toString(), webVtt);
                if (cue != null) cues.add(cue);
            } catch (IllegalArgumentException malformed) {
                problems.count(SubtitleReader.UNREADABLE);
            }
        }
        for (int rest = i; cues.size() >= MAX_CUES && rest < lines.length; rest++) {
            if (timing(lines[rest]) != null) {
                problems.count(SubtitleReader.TOO_MANY);
                break;
            }
        }
        return cues;
    }

    // One cue's raw text cleaned as a file's cues are; null when nothing is left to show or it is too short.
    public static SubtitleCue cue(long startMs, long endMs, String raw, boolean webVtt) {
        raw = cut(raw == null ? "" : raw);
        String cleaned = clean(raw.replace("\r\n", "\n").replace('\r', '\n'));
        if (cleaned.isEmpty() || endMs - startMs < MIN_CUE_MILLIS) return null;
        cleaned = cut(cleaned, MAX_CUE_TEXT_LENGTH);
        return new SubtitleCue(startMs, endMs, cleaned, webVtt ? reveals(raw, startMs, cleaned) : List.of());
    }

    private static String cut(String raw) {
        return cut(raw, MAX_RAW_CUE_LENGTH);
    }

    // Never between the two halves of a character outside the basic plane.
    private static String cut(String text, int most) {
        if (text.length() <= most) return text;
        return text.substring(0, Character.isHighSurrogate(text.charAt(most - 1)) ? most - 1 : most);
    }

    private static List<SubtitleCue.Reveal> reveals(String raw, long start, String cleaned) {
        Matcher tag = TIMESTAMP_TAG.matcher(raw);
        List<SubtitleCue.Reveal> reveals = new ArrayList<>();
        long at = start;
        while (tag.find() && reveals.size() < SubtitleCue.MAX_REVEALS - 1) {
            String shown = clean(raw.substring(0, tag.start()));
            if (!cleaned.startsWith(shown)) return List.of();
            reveals.add(new SubtitleCue.Reveal(at, shown.length()));
            at = Math.max(at, timeMs(tag, 1));
        }
        if (reveals.isEmpty()) return List.of();
        reveals.add(new SubtitleCue.Reveal(at, cleaned.length()));
        return reveals;
    }

    // A timing line, "[h:]mm:ss.mmm --> [h:]mm:ss.mmm", read by hand: an expression on every line of a fetched file
    // backtracks over long runs of digits. Null when the line holds none.
    static long[] timing(String line) {
        for (int arrow = line.indexOf("-->"); arrow >= 0; arrow = line.indexOf("-->", arrow + 1)) {
            int before = arrow;
            while (before > 0 && space(line.charAt(before - 1))) before--;
            long start = timeEndingAt(line, before);
            if (start < 0) continue;
            int after = arrow + 3;
            while (after < line.length() && space(line.charAt(after))) after++;
            long end = timeFrom(line, after);
            if (end >= 0) return new long[] {start, end};
        }
        return null;
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\t' || c == '\u000B' || c == '\f';
    }

    private static long timeEndingAt(String line, int end) {
        int ms = end - 3;
        if (ms < 6 || digits(line, ms, end) != 3 || !separator(line.charAt(ms - 1)) || digits(line, ms - 3, ms - 1) != 2
                || line.charAt(ms - 4) != ':' || digits(line, ms - 6, ms - 4) != 2) {
            return -1;
        }
        int minutes = ms - 6;
        long hours = 0;
        if (minutes >= 2 && line.charAt(minutes - 1) == ':' && digit(line.charAt(minutes - 2))) {
            int from = minutes - 1;
            while (from > 0 && digit(line.charAt(from - 1))) from--;
            if (minutes - 1 - from > MAX_HOUR_DIGITS) return -1;
            hours = Long.parseLong(line, from, minutes - 1, 10);
        }
        return millis(hours, line, minutes);
    }

    private static long timeFrom(String line, int from) {
        int run = from;
        while (run < line.length() && digit(line.charAt(run))) run++;
        int length = run - from;
        if (length >= 1 && length <= MAX_HOUR_DIGITS && clock(line, run + 1, true)) {
            return millis(Long.parseLong(line, from, run, 10), line, run + 1);
        }
        return length == 2 && clock(line, from, false) ? millis(0, line, from) : -1;
    }

    // "mm:ss.mmm" at at, or with hours "h:mm:ss.mmm" where at follows the hours' colon.
    private static boolean clock(String line, int at, boolean afterHours) {
        if (afterHours && (at > line.length() || line.charAt(at - 1) != ':')) return false;
        return at + 9 <= line.length() && digits(line, at, at + 2) == 2 && line.charAt(at + 2) == ':'
                && digits(line, at + 3, at + 5) == 2 && separator(line.charAt(at + 5))
                && digits(line, at + 6, at + 9) == 3;
    }

    private static long millis(long hours, String line, int minutes) {
        long min = Long.parseLong(line, minutes, minutes + 2, 10);
        long sec = Long.parseLong(line, minutes + 3, minutes + 5, 10);
        long ms = Long.parseLong(line, minutes + 6, minutes + 9, 10);
        return ((hours * 60 + min) * 60 + sec) * 1000 + ms;
    }

    private static int digits(String line, int from, int to) {
        if (from < 0 || to > line.length()) return -1;
        for (int i = from; i < to; i++) {
            if (!digit(line.charAt(i))) return -1;
        }
        return to - from;
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean separator(char c) {
        return c == '.' || c == ',';
    }

    private static long timeMs(Matcher m, int groupStart) {
        String hours = m.group(groupStart);
        if (hours != null && hours.length() > MAX_HOUR_DIGITS) {
            throw new IllegalArgumentException("a cue time too far on");
        }
        long h = hours == null ? 0 : Long.parseLong(hours);
        long min = Long.parseLong(m.group(groupStart + 1));
        long sec = Long.parseLong(m.group(groupStart + 2));
        long ms = Long.parseLong(m.group(groupStart + 3));
        return ((h * 60 + min) * 60 + sec) * 1000 + ms;
    }

    private static String clean(String text) {
        String stripped = ASS_OVERRIDE.matcher(text).replaceAll("");
        stripped = TIMESTAMP_TAG.matcher(stripped).replaceAll("");
        stripped = HTML_TAG.matcher(stripped).replaceAll("");
        stripped = shownText(decodeEntities(stripped));
        StringBuilder lines = new StringBuilder();
        for (String line : stripped.split("\n")) {
            if (line.isBlank()) continue;
            if (lines.length() > 0) lines.append('\n');
            lines.append(line.strip());
        }
        return lines.toString();
    }

    // What a player may be shown of a file's text: no control characters, and none of the direction overrides,
    // embeddings or isolates that could reorder it. Marks and newlines stay, so right-to-left text reads right.
    static boolean shown(int c) {
        if (c == '\n') return true;
        if (Character.isISOControl(c)) return false;
        return !(c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069);
    }

    // The direction marks and joiners right-to-left and joined scripts need.
    static boolean mark(int c) {
        return c == 0x200C || c == 0x200D || c == 0x200E || c == 0x200F || c == 0x061C;
    }

    static String shownText(String text) {
        int i = 0;
        while (i < text.length() && shown(text.charAt(i))) i++;
        if (i == text.length()) return text;
        StringBuilder out = new StringBuilder(text.length());
        out.append(text, 0, i);
        for (; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') out.append(' ');
            else if (shown(c)) out.append(c);
        }
        return out.toString();
    }

    static String decodeEntities(String text) {
        if (text.indexOf('&') < 0) return text;
        Matcher m = ENTITY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String decoded = switch (name) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "nbsp" -> " ";
                case "lrm", "rlm" -> "";
                default -> numeric(name);
            };
            m.appendReplacement(out, Matcher.quoteReplacement(decoded == null ? m.group() : decoded));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String numeric(String name) {
        if (!name.startsWith("#")) return null;
        try {
            int codePoint = name.length() > 1 && (name.charAt(1) == 'x' || name.charAt(1) == 'X')
                    ? Integer.parseInt(name.substring(2), 16)
                    : Integer.parseInt(name.substring(1));
            if (!Character.isValidCodePoint(codePoint) || Character.isISOControl(codePoint)
                    || codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                return null;
            }
            return new String(Character.toChars(codePoint));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
