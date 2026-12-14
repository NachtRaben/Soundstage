package com.nachtraben.soundstage.core.hive365;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

// A song request or shoutout as it goes to a station: the address from the built-in station only, and a body built
// here from cleaned text.
public record TextRequest(Form form, URI uri, String body, Map<String, String> headers) {
    public enum Form { REQUEST, SHOUTOUT }

    public static final int MAX_MESSAGE = 255;
    // The station joins artist and title as "artist - title" in one 255-character column.
    public static final int MAX_FIELD = 120;
    public static final long COOLDOWN_MILLIS = 5 * 60_000L;

    public static TextRequest plain(FeaturedStation station, Form form, String name, String first, String second) {
        String n = VoteRequest.name(name);
        String base = VoteRequest.backend(station);
        String body = body(form, n, first, second);
        if (base == null || form == null || n.isEmpty() || body == null) return null;
        return new TextRequest(form, URI.create(base + path(form)), body, Map.of("Content-Type", "application/json"));
    }

    // A server's own send for one of its players, under the station's key; the name must be the one in the body.
    public static TextRequest keyed(FeaturedStation station, Form form, String userName, String key, String first,
                                    String second) {
        String n = VoteRequest.ascii(userName, VoteRequest.MAX_KEYED_NAME);
        String k = VoteRequest.ascii(key, 256);
        String base = VoteRequest.backend(station);
        String body = body(form, n, first, second);
        if (base == null || form == null || n.isEmpty() || k.isEmpty() || body == null) return null;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-API-KEY", k);
        headers.put("X-USER-NAME", n);
        return new TextRequest(form, URI.create(base + "/key-secure" + path(form)), body, Map.copyOf(headers));
    }

    // Null when the form would be refused: an empty message, or an empty artist or title.
    static String body(Form form, String name, String first, String second) {
        if (form == Form.SHOUTOUT) {
            String message = clean(first, MAX_MESSAGE);
            if (message.isEmpty()) return null;
            return "{\"name\":" + json(name) + ",\"source\":" + json(VoteRequest.SOURCE) + ",\"message\":"
                    + json(message) + "}";
        }
        String artist = clean(first, MAX_FIELD);
        String title = clean(second, MAX_FIELD);
        if (artist.isEmpty() || title.isEmpty()) return null;
        return "{\"name\":" + json(name) + ",\"source\":" + json(VoteRequest.SOURCE) + ",\"songName\":"
                + json(artist + " - " + title) + "}";
    }

    // Typed or pasted text as the station stores it: no control, format, surrogate, private-use or unassigned code
    // points, whitespace runs as one space, clipped.
    public static String clean(String raw, int max) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        int[] count = {0};
        raw.strip().codePoints().forEach(c -> {
            boolean space = space(c);
            if (!space && !kept(c)) return;
            if (space && (out.length() == 0 || out.charAt(out.length() - 1) == ' ')) return;
            if (count[0]++ < max) out.appendCodePoint(space ? ' ' : c);
        });
        return out.toString().strip();
    }

    public static boolean space(int c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    // A character the station stores: not a control, format, surrogate, private-use or unassigned code point.
    public static boolean kept(int c) {
        int type = Character.getType(c);
        return !Character.isISOControl(c) && type != Character.FORMAT && type != Character.SURROGATE
                && type != Character.PRIVATE_USE && type != Character.UNASSIGNED;
    }

    public static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }

    private static String path(Form form) {
        return form == Form.SHOUTOUT ? "/shoutout" : "/songrequest";
    }
}
