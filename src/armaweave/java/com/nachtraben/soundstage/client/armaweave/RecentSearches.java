package com.nachtraben.soundstage.client.armaweave;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// The add bar's last source and recent searches, one list per source. This game's own: kept until it closes and never
// sent anywhere.
public final class RecentSearches {
    public static final int MAX = 8;
    public static final RecentSearches GAME = new RecentSearches();

    private final Map<String, Deque<String>> bySource = new HashMap<>();
    private String lastSource = "";

    public String lastSource(String fallback) {
        return lastSource.isEmpty() ? fallback : lastSource;
    }

    public void source(String prefix) {
        lastSource = prefix;
    }

    // Newest first; the same words again move to the front instead of showing twice.
    public void searched(String source, String words) {
        String text = words == null ? "" : words.strip();
        if (text.isEmpty()) return;
        Deque<String> list = bySource.computeIfAbsent(source, s -> new ArrayDeque<>());
        list.removeIf(text::equalsIgnoreCase);
        list.addFirst(text);
        while (list.size() > MAX) list.removeLast();
    }

    public List<String> of(String source) {
        Deque<String> list = bySource.get(source);
        return list == null ? List.of() : List.copyOf(list);
    }
}
