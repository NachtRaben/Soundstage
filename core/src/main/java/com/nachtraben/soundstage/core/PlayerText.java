package com.nachtraben.soundstage.core;

import java.util.ArrayList;
import java.util.List;

public record PlayerText(String key, List<String> args) {

    // A unit separator never appears in a key, so a plain string field of an old packet can carry one.
    private static final char SEPARATOR = '\u001F';

    public PlayerText {
        key = key == null ? "" : key;
        args = List.copyOf(args);
    }

    // A record separator opens a text that is words, not a key: an add-on's, which the player's game cannot translate.
    private static final char LITERAL = '\u001E';

    public static PlayerText literal(String words) {
        StringBuilder clean = new StringBuilder().append(LITERAL);
        for (int i = 0; words != null && i < words.length(); i++) {
            char c = words.charAt(i);
            clean.append(Character.isISOControl(c) || c == SEPARATOR ? ' ' : c);
        }
        return new PlayerText(clean.toString(), List.of());
    }

    public boolean isLiteral() {
        return !key.isEmpty() && key.charAt(0) == LITERAL;
    }

    public String words() {
        return isLiteral() ? key.substring(1) : key;
    }

    // A group separator opens an argument that is itself a key with its own words, joined by file separators: a
    // reason or a count the player's game translates inside the sentence around it.
    private static final char NESTED = '\u001D';
    private static final char NESTED_ARG = '\u001C';

    public static String nested(String key, Object... args) {
        StringBuilder out = new StringBuilder().append(NESTED).append(clean(key));
        for (Object arg : args) out.append(NESTED_ARG).append(clean(String.valueOf(arg)));
        return out.toString();
    }

    public static PlayerText nestedIn(String arg) {
        if (arg == null || arg.isEmpty() || arg.charAt(0) != NESTED) return null;
        String[] parts = arg.substring(1).split(String.valueOf(NESTED_ARG), -1);
        return new PlayerText(parts[0], List.of(parts).subList(1, parts.length));
    }

    // An escape opens an argument that is a language tag, which the player's game names in its reader's own words.
    private static final char LANGUAGE = '\u001B';

    public static String language(String tag) {
        return LANGUAGE + clean(tag == null ? "" : tag.strip());
    }

    public static String languageIn(String arg) {
        return arg == null || arg.isEmpty() || arg.charAt(0) != LANGUAGE ? null : arg.substring(1);
    }

    // Words from outside the mod (a link a player typed, a source's message) as an argument that can open no key.
    public static String plain(String text) {
        return text == null ? "" : clean(text);
    }

    private static String clean(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c == SEPARATOR || c == NESTED || c == NESTED_ARG || c == LANGUAGE ? ' ' : c);
        }
        return out.toString();
    }

    public static PlayerText of(String key, Object... args) {
        List<String> text = new ArrayList<>(args.length);
        for (Object arg : args) text.add(String.valueOf(arg));
        return new PlayerText(key, text);
    }

    public String encode() {
        StringBuilder out = new StringBuilder(key);
        for (String arg : args) out.append(SEPARATOR).append(arg.replace(SEPARATOR, ' '));
        return out.toString();
    }

    // At most max chars: the longest plain arguments are shortened first, so no argument is lost and no key is cut.
    public String encode(int max) {
        String whole = encode();
        int excess = whole.length() - max;
        if (excess <= 0) return whole;
        List<String> fitted = new ArrayList<>(args);
        while (excess > 0) {
            int longest = -1;
            for (int i = 0; i < fitted.size(); i++) {
                String arg = fitted.get(i);
                if (arg.isEmpty() || arg.charAt(0) == NESTED || arg.charAt(0) == LANGUAGE) continue;
                if (longest < 0 || arg.length() > fitted.get(longest).length()) longest = i;
            }
            if (longest < 0) return whole.substring(0, max);
            String arg = fitted.get(longest);
            int keep = Math.max(0, arg.length() - excess);
            if (keep > 0 && Character.isHighSurrogate(arg.charAt(keep - 1))) keep--;
            excess -= arg.length() - keep;
            fitted.set(longest, arg.substring(0, keep));
        }
        return new PlayerText(key, fitted).encode();
    }

    public static PlayerText decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) return of("");
        String[] parts = encoded.split(String.valueOf(SEPARATOR), -1);
        return new PlayerText(parts[0], List.of(parts).subList(1, parts.length));
    }
}
