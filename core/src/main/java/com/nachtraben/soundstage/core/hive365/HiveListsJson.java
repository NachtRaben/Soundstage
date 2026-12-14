package com.nachtraben.soundstage.core.hive365;

import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Reads the station's answers into the lists' records, keeping only what the app shows.
public final class HiveListsJson {
    // The backend files the station's AutoDJ under this streamer; the older data service used 0.
    public static final int AUTODJ_STREAMER = 99_999_999;
    private static final long DAY = 86_400_000L;
    private static final Pattern ENTITY = Pattern.compile("&(amp|lt|gt|quot|#39);");
    private static final Pattern IMAGE = Pattern.compile("(?i).*\\.(png|jpe?g|gif|webp)$");

    private HiveListsJson() {}

    // A now-playing answer's song_history, newest first, as AzuraCast sends it.
    public static List<HiveLists.Played> recent(JsonBrowser np, Predicate<String> placeholderArt) {
        List<HiveLists.Played> out = new ArrayList<>();
        if (np == null || np.isNull()) return out;
        for (JsonBrowser entry : np.get("song_history").values()) {
            if (out.size() >= HiveLists.MAX_RECENT) break;
            JsonBrowser song = entry.get("song");
            String title = decode(song.get("title").text());
            if (title.isEmpty()) title = decode(song.get("text").text());
            if (title.isEmpty()) continue;
            String art = text(song.get("art").text());
            out.add(new HiveLists.Played(title, decode(song.get("artist").text()),
                    placeholderArt.test(art) ? "" : HivePictures.cover(art),
                    Math.max(0, entry.get("played_at").asLong(0)) * 1000));
        }
        return out;
    }

    public static List<HiveLists.Top40> top40(String json, Predicate<String> placeholderArt) throws IOException {
        List<HiveLists.Top40> out = new ArrayList<>();
        for (JsonBrowser entry : JsonBrowser.parse(json).values()) {
            int place = (int) entry.get("place").asLong(0);
            if (place < 1 || place > HiveLists.MAX_TOP40) continue;
            JsonBrowser song = entry.get("song");
            String title = decode(song.get("title").text());
            if (title.isEmpty()) title = decode(song.get("text").text());
            String art = text(song.get("art").text());
            out.add(new HiveLists.Top40(place, title, decode(song.get("artist").text()),
                    placeholderArt.test(art) ? "" : HivePictures.cover(art)));
        }
        out.sort(Comparator.comparingInt(HiveLists.Top40::place));
        return out.size() > HiveLists.MAX_TOP40 ? out.subList(0, HiveLists.MAX_TOP40) : out;
    }

    // The backend's camelCase and the older data service's snake_case both read; times arrive in seconds.
    // Two days back to eight ahead, so a day back to a week ahead holds in any time zone; the backend's window is that.
    public static List<HiveLists.Show> schedule(String json, String autoDjName, long nowMillis) throws IOException {
        long from = nowMillis - 2 * DAY;
        long until = nowMillis + 8 * DAY;
        List<HiveLists.Show> out = new ArrayList<>();
        for (JsonBrowser slot : JsonBrowser.parse(json).values()) {
            JsonBrowser streamer = slot.get("streamer");
            int id = (int) streamer.get("id").asLong(0);
            String name = decode(streamer.get("name").text());
            String art = text(streamer.get("art").text());
            if (art.isEmpty()) art = text(streamer.get("avatar").text());
            String title = decode(either(slot, "showTitle", "show_title").text());
            long start = either(slot, "startTimestamp", "start_timestamp").asLong(0) * 1000;
            long end = either(slot, "endTimestamp", "end_timestamp").asLong(0) * 1000;
            if (start <= 0 || end <= start || end < from || start > until) continue;
            boolean autoDj = id == 0 || id == AUTODJ_STREAMER || name.equalsIgnoreCase(autoDjName);
            out.add(new HiveLists.Show(id, name, art, title, start, end, autoDj));
        }
        out.sort(Comparator.comparingLong(HiveLists.Show::startMillis));
        return out.size() > HiveLists.MAX_SHOWS ? out.subList(0, HiveLists.MAX_SHOWS) : out;
    }

    // Newest first, as the app sorts them.
    public static List<HiveLists.News> news(String json) throws IOException {
        List<HiveLists.News> out = new ArrayList<>();
        for (JsonBrowser post : JsonBrowser.parse(json).values()) {
            List<String> images = new ArrayList<>();
            for (JsonBrowser a : post.get("attachments").values()) {
                String id = text(a.get("id").text());
                if (!id.isEmpty() && IMAGE.matcher(text(a.get("filename").text())).matches()) images.add(id);
            }
            JsonBrowser author = post.get("author");
            out.add(new HiveLists.News(text(post.get("id").text()), text(author.get("username").text()),
                    text(author.get("id").text()), HiveNewsText.clean(text(post.get("content").text())),
                    instant(post.get("timestamp").text()), images));
        }
        out.sort(Comparator.comparingLong(HiveLists.News::timeMillis).reversed());
        return out.size() > HiveLists.MAX_NEWS ? out.subList(0, HiveLists.MAX_NEWS) : out;
    }

    private static JsonBrowser either(JsonBrowser o, String a, String b) {
        JsonBrowser v = o.get(a);
        return v.isNull() ? o.get(b) : v;
    }

    private static long instant(String s) {
        try {
            return s == null ? 0 : Instant.parse(s.strip()).toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    public static String decode(String raw) {
        String s = text(raw);
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String r = switch (m.group(1)) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                default -> "'";
            };
            m.appendReplacement(out, Matcher.quoteReplacement(r));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String text(String s) {
        return s == null ? "" : s.strip();
    }
}
