package com.nachtraben.soundstage.core.hive365;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A Discord post as the app shows it: mentions removed, a one-line preview, and simple headings, bullets and links.
public final class HiveNewsText {
    public static final long FRESH_MILLIS = 14L * 86_400_000L;

    public enum Kind { PARAGRAPH, HEADING, BULLET }

    public record Span(String text, boolean bold, boolean italic, String url) {}

    public record Block(Kind kind, int level, List<Span> spans) {
        public String plain() {
            StringBuilder b = new StringBuilder();
            for (Span s : spans) b.append(s.text());
            return b.toString();
        }
    }

    public record Preview(String title, String body) {}

    // Heading sizes as a multiple of the body size, like Discord; every line is its size plus LINE_EXTRA.
    public static final float H1_SCALE = 1.5f;
    public static final float H2_SCALE = 1.25f;
    public static final int LINE_EXTRA = 7;

    private static final Pattern MENTIONS = Pattern.compile("(?i)@(everyone|here)\\b|<(@[!&]?|#)\\d+>|<a?:\\w+:\\d+>");
    private static final Pattern LEADING = Pattern.compile("(?i)^(@everyone|@here|<@!?\\d+>|<@&\\d+>|<#\\d+>)");
    private static final Pattern MARKUP = Pattern.compile("[#*_`>\\[\\]]");
    private static final Pattern HEADING = Pattern.compile("^(#{1,3})\\s+(.+)$");
    private static final Pattern BULLET = Pattern.compile("^[-*•]\\s+(.+)$");
    private static final Pattern LINK = Pattern.compile("^\\[([^\\]]+)]\\((https://[^)\\s]+)\\)");
    private static final Pattern BARE = Pattern.compile("^https://[^\\s<>()]+");

    private HiveNewsText() {}

    public static boolean fresh(long timeMillis, long nowMillis) {
        return timeMillis > 0 && nowMillis - timeMillis < FRESH_MILLIS;
    }

    public static String clean(String content) {
        String s = MENTIONS.matcher(content).replaceAll("");
        StringBuilder out = new StringBuilder();
        for (String line : s.split("\n", -1)) {
            if (out.length() > 0) out.append('\n');
            out.append(line.stripTrailing());
        }
        return out.toString().strip().replaceAll("\n{3,}", "\n\n");
    }

    public static String preview(String content) {
        String s = content.stripLeading();
        while (true) {
            Matcher m = LEADING.matcher(s);
            if (!m.find()) break;
            s = s.substring(m.end()).stripLeading();
        }
        return MARKUP.matcher(s).replaceAll("").replaceAll("\\s+", " ").strip();
    }

    // The first https address in a post, as the app opens it when tapped; empty when the post has none.
    public static String firstLink(String content) {
        for (Block b : parse(content)) {
            for (Span s : b.spans()) {
                if (s.url() != null) return s.url();
            }
        }
        return "";
    }

    // The post's first heading becomes a title line; the rest is flattened to one line of body.
    public static Preview previewOf(String content) {
        String s = content.stripLeading();
        while (true) {
            Matcher m = LEADING.matcher(s);
            if (!m.find()) break;
            s = s.substring(m.end()).stripLeading();
        }
        int nl = s.indexOf('\n');
        String first = (nl < 0 ? s : s.substring(0, nl)).strip();
        Matcher h = HEADING.matcher(first);
        if (!h.find()) return new Preview("", preview(s));
        StringBuilder title = new StringBuilder();
        for (Span sp : inline(h.group(2), false, false)) title.append(sp.text());
        return new Preview(title.toString().strip(), preview(nl < 0 ? "" : s.substring(nl + 1)));
    }

    public static List<Block> parse(String content) {
        List<Block> out = new ArrayList<>();
        List<String> para = new ArrayList<>();
        for (String line : clean(content).split("\n", -1)) {
            String t = line.strip();
            Matcher h = HEADING.matcher(t);
            Matcher b = BULLET.matcher(t);
            if (t.isEmpty()) {
                flush(out, para);
            } else if (h.find()) {
                flush(out, para);
                out.add(new Block(Kind.HEADING, h.group(1).length(), inline(h.group(2), false, false)));
            } else if (b.find()) {
                flush(out, para);
                out.add(new Block(Kind.BULLET, 0, inline(b.group(1), false, false)));
            } else {
                para.add(t);
            }
        }
        flush(out, para);
        return out;
    }

    private static void flush(List<Block> out, List<String> para) {
        if (!para.isEmpty()) out.add(new Block(Kind.PARAGRAPH, 0, inline(String.join("\n", para), false, false)));
        para.clear();
    }

    static List<Span> inline(String s, boolean bold, boolean italic) {
        List<Span> spans = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        Matcher link = LINK.matcher(s);
        Matcher bare = BARE.matcher(s);
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("**", i)) {
                int end = s.indexOf("**", i + 2);
                if (end > i + 2) {
                    flush(spans, buf, bold, italic);
                    spans.addAll(inline(s.substring(i + 2, end), true, italic));
                    i = end + 2;
                    continue;
                }
            }
            char c = s.charAt(i);
            if ((c == '*' || c == '_') && i + 1 < s.length()) {
                int end = s.indexOf(c, i + 1);
                if (end > i + 1 && !Character.isWhitespace(s.charAt(i + 1))
                        && (c == '*' || i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1)))) {
                    flush(spans, buf, bold, italic);
                    spans.addAll(inline(s.substring(i + 1, end), bold, true));
                    i = end + 1;
                    continue;
                }
            }
            if (c == '[' && link.region(i, s.length()).lookingAt()) {
                flush(spans, buf, bold, italic);
                spans.add(new Span(link.group(1), bold, italic, link.group(2)));
                i = link.end();
                continue;
            }
            if (s.startsWith("https://", i) && bare.region(i, s.length()).lookingAt()) {
                int end = bare.end();
                while (end > i && ".,!?;:".indexOf(s.charAt(end - 1)) >= 0) end--;
                String u = s.substring(i, end);
                flush(spans, buf, bold, italic);
                spans.add(new Span(u, bold, italic, u));
                i = end;
                continue;
            }
            buf.append(c);
            i++;
        }
        flush(spans, buf, bold, italic);
        return spans;
    }

    private static void flush(List<Span> spans, StringBuilder buf, boolean bold, boolean italic) {
        if (buf.length() > 0) spans.add(new Span(buf.toString(), bold, italic, null));
        buf.setLength(0);
    }
}
