package com.nachtraben.soundstage.core.hive365;

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class CentrifugoLines {
    public static final String PING = "{}";
    public static final long SILENT_DEAD_MILLIS = 90_000;
    public static final int MAX_FRAME = 1 << 20;

    private CentrifugoLines() {}

    public static String subscribe(String channel) {
        return "{\"subs\":{\"" + channel.replace("\"", "") + "\":{}}}";
    }

    // One frame may carry several JSON lines.
    public static List<String> split(CharSequence frame) {
        List<String> lines = new ArrayList<>();
        if (frame == null) return lines;
        for (String line : frame.toString().split("\n")) {
            String t = line.strip();
            if (!t.isEmpty()) lines.add(t);
        }
        return lines;
    }

    public static boolean isPing(String line) {
        return PING.equals(line.replace(" ", ""));
    }

    // The publication's now-playing body, or null for anything else (connect replies, other channels).
    public static JsonBrowser nowPlaying(String line, String channel) {
        if (!line.contains("\"pub\"")) return null;
        try {
            JsonBrowser json = JsonBrowser.parse(line);
            JsonBrowser push = json.get("push");
            JsonBrowser root = push.isNull() ? json : push;
            String ch = root.get("channel").text();
            if (ch != null && !ch.equals(channel)) return null;
            JsonBrowser np = root.get("pub").get("data").get("np");
            return np.isNull() ? null : np;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
