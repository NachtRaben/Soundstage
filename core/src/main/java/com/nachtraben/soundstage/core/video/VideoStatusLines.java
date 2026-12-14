package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.PlayerText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// What an operator reads about video: each receiver's picture in one plain line, then each player watching once.
public final class VideoStatusLines {
    public static final String KEY = "chat.soundstage.status.";
    public static final String HEADING = KEY + "heading.";
    public static final String TITLE = KEY + "title.";
    public static final String DETAIL = KEY + "detail";

    public enum Picture {
        SENT,
        PROCESSOR,
        CARD,
        ADDON,
        WAITING,
        HELD,
        SOUND_ONLY,
        NONE
    }

    // A waiting picture's reason as the decoders page keys it; the same word names it under KEY + "why.".
    public static final String PAGE_REASON = "gui.soundstage.page.decoders.reason_";

    // `why` is a reason under KEY + "why.", or empty; `detail` the technical words an operator may act on, or empty.
    public record Receiver(String position, Picture picture, String why, List<Player> viewers, int cantShow,
                           String detail) {
        public Receiver {
            why = why == null ? "" : why;
            detail = detail == null ? "" : detail;
            viewers = List.copyOf(viewers);
        }

        // A picture that waits, or that was given up for good and leaves the sound alone.
        public static Receiver waiting(String position, String pageReason, List<Player> viewers) {
            String why = pageReason != null && pageReason.startsWith(PAGE_REASON)
                    ? pageReason.substring(PAGE_REASON.length()) : "";
            Picture picture = why.startsWith("given_up") ? Picture.SOUND_ONLY : Picture.WAITING;
            return new Receiver(position, picture, why, viewers, 0, "");
        }
    }

    // `id` tells players apart, so one watching several receivers is listed once.
    public record Player(String id, String name, VideoCapabilities capabilities) {
    }

    // One card of the operators' page: each part encoded words; kind is "heading", "good", "warn" or "plain".
    public record Card(String label, String value, String kind, String detail) {
    }

    private VideoStatusLines() {
    }

    // A heading over each group, then each receiver or player with its detail: as cards, or as lines.
    public static List<Card> cards(List<Receiver> receivers) {
        List<Card> out = new ArrayList<>();
        for (Row row : rows(receivers)) {
            out.add(new Card(encoded(row.label()), encoded(row.value()), row.kind(), encoded(row.detail())));
        }
        return out;
    }

    public static List<PlayerText> lines(List<Receiver> receivers) {
        List<PlayerText> out = new ArrayList<>();
        for (Row row : rows(receivers)) {
            if (row.label() != null) out.add(row.label());
            if (row.value() != null) out.add(row.value());
            if (row.detail() != null) out.add(row.detail());
        }
        return out;
    }

    // A heading has no value, and the list of nothing playing has a value alone.
    private record Row(PlayerText label, PlayerText value, String kind, PlayerText detail) {
    }

    private static List<Row> rows(List<Receiver> receivers) {
        if (receivers.isEmpty()) return List.of(new Row(null, PlayerText.of(KEY + "no_video"), "plain", null));
        List<Row> out = new ArrayList<>();
        Map<String, Player> players = new LinkedHashMap<>();
        out.add(heading("receivers"));
        for (Receiver receiver : receivers) {
            out.add(new Row(PlayerText.of(TITLE + "receiver", receiver.position()), line(receiver), kind(receiver),
                    receiver.detail().isEmpty() ? null : PlayerText.of(DETAIL, receiver.detail())));
            for (Player player : receiver.viewers()) players.putIfAbsent(player.id(), player);
        }
        if (players.isEmpty()) return out;
        out.add(heading("players"));
        for (Player player : players.values()) {
            PlayerText shows = shows(player.capabilities());
            String way = way(player.capabilities());
            out.add(new Row(PlayerText.of(TITLE + "player", player.name()), shows,
                    shows.key().equals(KEY + "player.none") ? "warn" : "plain",
                    way == null ? null : PlayerText.of(DETAIL + "." + way)));
        }
        return out;
    }

    private static Row heading(String group) {
        return new Row(PlayerText.of(HEADING + group), null, "heading", null);
    }

    private static String encoded(PlayerText text) {
        return text == null ? "" : text.encode();
    }

    static String kind(Receiver receiver) {
        return switch (receiver.picture()) {
            case SENT -> receiver.cantShow() > 0 ? "warn" : "good";
            case ADDON -> "good";
            case WAITING, HELD, SOUND_ONLY -> "warn";
            default -> "plain";
        };
    }

    static PlayerText line(Receiver receiver) {
        String viewers = viewers(receiver.viewers().size());
        String picture = KEY + "picture.";
        return switch (receiver.picture()) {
            case SENT -> receiver.cantShow() > 0 ? PlayerText.of(picture + "sent_some", viewers)
                    : PlayerText.of(picture + "sent", viewers);
            case PROCESSOR, CARD, WAITING, HELD, SOUND_ONLY -> PlayerText.of(
                    picture + receiver.picture().name().toLowerCase(Locale.ROOT),
                    PlayerText.nested(KEY + "why." + (receiver.why().isEmpty() ? fallback(receiver.picture())
                            : receiver.why())), viewers);
            case ADDON -> PlayerText.of(picture + "addon", viewers);
            case NONE -> PlayerText.of(picture + "none", viewers);
        };
    }

    private static String fallback(Picture picture) {
        return switch (picture) {
            case WAITING -> "waiting";
            case HELD -> "held";
            case SOUND_ONLY -> "given_up";
            default -> Passthrough.Why.FORMAT;
        };
    }

    static String viewers(int count) {
        if (count == 0) return PlayerText.nested(KEY + "viewers_none");
        if (count == 1) return PlayerText.nested(KEY + "viewers_one");
        return PlayerText.nested(KEY + "viewers", count);
    }

    // The kinds of picture a player's game can show, and how large; one size when every kind has the same.
    static PlayerText shows(VideoCapabilities capabilities) {
        List<Map.Entry<VideoCodec, VideoCapabilities.Support>> decoded = new ArrayList<>();
        for (VideoCodec codec : VideoCodec.values()) {
            VideoCapabilities.Support support = capabilities.codecs().get(codec);
            if (support != null && support.decodes()) decoded.add(Map.entry(codec, support));
        }
        if (capabilities == VideoCapabilities.LEGACY) return PlayerText.of(KEY + "player.legacy");
        if (decoded.isEmpty()) return PlayerText.of(KEY + "player.none");
        VideoCapabilities.Support first = decoded.get(0).getValue();
        boolean oneSize = decoded.stream().allMatch(entry -> entry.getValue().maxWidth() == first.maxWidth()
                && entry.getValue().maxHeight() == first.maxHeight());
        StringBuilder kinds = new StringBuilder();
        for (Map.Entry<VideoCodec, VideoCapabilities.Support> entry : decoded) {
            if (kinds.length() > 0) kinds.append(", ");
            kinds.append(entry.getKey().label());
            if (!oneSize) kinds.append(' ').append(size(entry.getValue()));
        }
        return oneSize ? PlayerText.of(KEY + "player.shows_up_to", kinds, size(first))
                : PlayerText.of(KEY + "player.shows", kinds);
    }

    private static String size(VideoCapabilities.Support support) {
        return support.maxWidth() + "x" + support.maxHeight();
    }

    // A game with decoders decodes on its own computer; whether on its graphics card is not reported.
    private static String way(VideoCapabilities capabilities) {
        if (capabilities == VideoCapabilities.LEGACY || capabilities.codecs().values().stream()
                .noneMatch(VideoCapabilities.Support::decodes)) {
            return null;
        }
        return "computer";
    }
}
