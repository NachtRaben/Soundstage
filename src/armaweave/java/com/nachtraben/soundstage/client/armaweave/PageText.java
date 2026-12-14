package com.nachtraben.soundstage.client.armaweave;

import java.util.List;

final class PageText {
    private PageText() {}

    // The label of the row that sets key, or empty when none does.
    static String labelOf(List<PageWorld.Choice> rows, String key) {
        for (PageWorld.Choice row : rows) if (row.key().equals(key)) return row.label();
        return "";
    }

    static boolean offers(List<PageWorld.Choice> rows, String key) {
        for (PageWorld.Choice row : rows) if (row.key().equals(key)) return true;
        return false;
    }

    // At most max characters as a reader counts them, so an emoji at the cut is kept whole, never halved.
    static String clip(String text, int max) {
        if (text.codePointCount(0, text.length()) <= max) return text;
        return text.substring(0, text.offsetByCodePoints(0, max));
    }
}
