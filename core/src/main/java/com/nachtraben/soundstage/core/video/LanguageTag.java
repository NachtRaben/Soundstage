package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The one reading of a language tag's parts, split on '-' or '_' as a client or a file writes them.
public final class LanguageTag {

    private static final String[] NONE = new String[0];

    private LanguageTag() {}

    // Its parts, stripped, with trailing empty parts dropped; empty for a blank tag.
    public static String[] parts(String tag) {
        if (tag == null) return NONE;
        String s = tag.strip();
        List<String> parts = new ArrayList<>(3);
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == '-' || s.charAt(i) == '_') {
                parts.add(s.substring(start, i));
                start = i + 1;
            }
        }
        int n = parts.size();
        while (n > 0 && parts.get(n - 1).isEmpty()) n--;
        return n == 0 ? NONE : parts.subList(0, n).toArray(NONE);
    }

    // The first part in lower case, or null where it is empty.
    public static String base(String tag) {
        String[] parts = parts(tag);
        return parts.length == 0 || parts[0].isEmpty() ? null : parts[0].toLowerCase(Locale.ROOT);
    }
}
