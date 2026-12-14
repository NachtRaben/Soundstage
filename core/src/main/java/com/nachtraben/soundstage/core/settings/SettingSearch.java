package com.nachtraben.soundstage.core.settings;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Finds settings by the words a player types: every word must match, and the best matches come first. The text of each
// entry is folded once, when the search is made, so a key press costs one pass over the entries.
public final class SettingSearch {
    // scope orders ties (smaller first); order is the entry's place in the declared list.
    public record Item(String id, String title, String hint, String place, int scope, int order) {}

    private static final int WHOLE_PHRASE = 0;
    private static final int WORD_STARTS = 1;
    private static final int IN_TITLE = 2;
    private static final int ELSEWHERE = 3;

    private final Item[] items;
    private final String[] titles;
    private final String[] others;
    private final int cap;

    public SettingSearch(List<Item> entries, int cap) {
        this.items = entries.toArray(new Item[0]);
        this.cap = cap;
        titles = new String[items.length];
        others = new String[items.length];
        for (int i = 0; i < items.length; i++) {
            titles[i] = fold(items[i].title());
            others[i] = titles[i] + ' ' + fold(items[i].hint()) + ' ' + fold(items[i].place());
        }
    }

    // Lower case without accents, so "e" finds the accented letter and a dotted capital I finds "i".
    public static String fold(String text) {
        if (text == null || text.isEmpty()) return "";
        String parts = Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(parts.length());
        for (int i = 0; i < parts.length(); i++) {
            char c = parts.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
            out.append(c == 'ı' ? 'i' : c);
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    private static List<String> words(String folded) {
        List<String> out = new ArrayList<>();
        int start = -1;
        for (int i = 0; i <= folded.length(); i++) {
            boolean space = i == folded.length() || Character.isWhitespace(folded.charAt(i));
            if (!space && start < 0) start = i;
            if (space && start >= 0) {
                out.add(folded.substring(start, i));
                start = -1;
            }
        }
        return out;
    }

    private static boolean startsAWord(String text, String word) {
        int at = text.indexOf(word);
        while (at >= 0) {
            if (at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1))) return true;
            at = text.indexOf(word, at + 1);
        }
        return false;
    }

    // The ids that match, best first, at most the cap; nothing for an empty query.
    public List<String> find(String query) {
        List<String> words = words(fold(query));
        if (words.isEmpty()) return List.of();
        String phrase = String.join(" ", words);
        int[] rank = new int[items.length];
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < items.length; i++) {
            rank[i] = rankOf(i, words, phrase);
            if (rank[i] >= 0) hits.add(i);
        }
        hits.sort((a, b) -> {
            if (rank[a] != rank[b]) return Integer.compare(rank[a], rank[b]);
            if (items[a].scope() != items[b].scope()) return Integer.compare(items[a].scope(), items[b].scope());
            return Integer.compare(items[a].order(), items[b].order());
        });
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < hits.size() && i < cap; i++) ids.add(items[hits.get(i)].id());
        return ids;
    }

    // -1 when a word is missing from the entry's words altogether.
    private int rankOf(int i, List<String> words, String phrase) {
        boolean inTitle = true;
        boolean startsWords = true;
        for (String word : words) {
            if (!others[i].contains(word)) return -1;
            if (!titles[i].contains(word)) inTitle = false;
            if (!startsAWord(titles[i], word)) startsWords = false;
        }
        if (titles[i].startsWith(phrase)) return WHOLE_PHRASE;
        if (startsWords) return WORD_STARTS;
        return inTitle ? IN_TITLE : ELSEWHERE;
    }
}
