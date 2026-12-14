package com.nachtraben.soundstage.core.acoustics.data;

import com.nachtraben.soundstage.core.acoustics.model.Bands;

// How a key's value is edited: a choice from its names, one number per region, one number, or text as the file has it.
public enum ValueShape {
    CHOICE, REGIONS, NUMBER, TEXT;

    // Lists of four that are not one number per region.
    private static final String[] NOT_REGIONS = {"bands.", "pan.", ".beam_deg", ".splay_deg", ".peaks_hz_q_db"};

    public static ValueShape of(String key, String text) {
        if (Choices.of(key) != null) return CHOICE;
        for (String part : NOT_REGIONS) {
            if (part.endsWith(".") ? key.startsWith(part) : key.endsWith(part)) return TEXT;
        }
        String[] items = Tsv.list(text);
        if (items.length == Bands.COUNT && numbers(items)) return REGIONS;
        return items.length == 1 && numbers(items) ? NUMBER : TEXT;
    }

    private static boolean numbers(String[] items) {
        for (String item : items) {
            if (Double.isNaN(AcousticsLoader.parse(item))) return false;
        }
        return true;
    }
}
