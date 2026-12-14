package com.nachtraben.soundstage.client.armaweave;

import java.util.Locale;

// The words the tuning page shows for a key, a mechanic, a choice or a setup, from the language files; a key with no
// words of its own shows as it is written.
final class TuningText {
    private final PageWorld game;

    TuningText(PageWorld game) {
        this.game = game;
    }

    String text(String key, Object... args) {
        return game.text(key, args);
    }

    private String found(String key) {
        return game.hasText(key) ? game.text(key) : null;
    }

    // A key's plain name. A kind's column is named once for every kind.
    String name(String key) {
        String own = found("gui.soundstage.tuning.v." + key);
        if (own != null) return own;
        if (key.startsWith("kind.")) return columnName(column(key));
        if (key.startsWith("pan.")) return game.text("gui.soundstage.tuning.v.pan.generic");
        return key;
    }

    String help(String key) {
        String own = found("gui.soundstage.tuning.v." + key + ".help");
        if (own != null) return own;
        if (key.startsWith("kind.")) return columnHelp(column(key));
        if (key.startsWith("pan.")) return game.text("gui.soundstage.tuning.v.pan.generic.help");
        return "";
    }

    String columnName(String column) {
        String own = found("gui.soundstage.tuning.c." + column);
        return own != null ? own : column;
    }

    String columnHelp(String column) {
        String own = found("gui.soundstage.tuning.c." + column + ".help");
        return own != null ? own : "";
    }

    // The part of kind.<id>.<column> after the id.
    static String column(String key) {
        int dot = key.indexOf('.', 5);
        return dot < 0 ? key : key.substring(dot + 1);
    }

    static String kindId(String key) {
        int dot = key.indexOf('.', 5);
        return dot < 0 ? key : key.substring(5, dot);
    }

    String mechanic(String id) {
        String own = found("gui.soundstage.tuning.m." + id);
        return own != null ? own : id;
    }

    String about(String id) {
        String own = found("gui.soundstage.tuning.m." + id + ".about");
        return own != null ? own : "";
    }

    // A choice's words are filed under its key, or under its column for a kind's choice.
    String optionLabel(String key, String name) {
        String own = found("gui.soundstage.tuning.o." + choiceId(key) + "." + name);
        return own != null ? own : name;
    }

    String optionHelp(String key, String name) {
        String own = found("gui.soundstage.tuning.o." + choiceId(key) + "." + name + ".help");
        return own != null ? own : "";
    }

    static String choiceId(String key) {
        return key.startsWith("kind.") ? column(key) : key;
    }

    String setup(String id) {
        String own = found("gui.soundstage.tuning.setup_name." + id.toLowerCase(Locale.ROOT).replace('-',
                '_').replace('.', '_'));
        return own != null ? own : id;
    }
}
