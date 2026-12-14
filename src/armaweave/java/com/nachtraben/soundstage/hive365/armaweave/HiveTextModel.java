package com.nachtraben.soundstage.hive365.armaweave;

import com.nachtraben.soundstage.core.hive365.TextRequest;
import com.nachtraben.soundstage.client.armaweave.PageGame;
import com.nachtraben.soundstage.core.hive365.StationPalette;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

import java.util.function.Consumer;

// The app's text dialog for one field of a request or shoutout. The text is clipped and cleaned here, never trusted
// from the page, and only Save hands it back.
@Getter
public final class HiveTextModel {
    private final String title;
    private final String label;
    private final String placeholder;
    private final String icon;
    private final int max;
    private final String colours;
    private final Consumer<String> saved;
    private String text;

    public HiveTextModel(String title, String label, String placeholder, String icon, String text, int max,
                         StationPalette.Tokens tokens, Consumer<String> saved) {
        this.title = title;
        this.label = label;
        this.placeholder = placeholder;
        this.icon = icon;
        this.max = max;
        this.colours = HivePopups.colours(tokens);
        this.saved = saved;
        this.text = clean(text, max);
    }

    public String getCounter() {
        return text.codePointCount(0, text.length()) + " / " + max;
    }

    @UiAction
    public void text(String value) {
        text = clean(value, max);
    }

    @UiAction
    public void save() {
        PageGame.GAME.closeScreen();
        saved.accept(text.strip());
    }

    @UiAction
    public void cancel() {
        PageGame.GAME.closeScreen();
    }

    // What is typed, kept as the station will keep it but with its spaces as typed, so a word can follow one; counted
    // in characters as the send counts them.
    public static String clean(String value, int max) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        int[] count = {0};
        value.codePoints().forEach(c -> {
            boolean space = TextRequest.space(c);
            if ((space || TextRequest.kept(c)) && count[0]++ < max) sb.appendCodePoint(space ? ' ' : c);
        });
        return sb.toString();
    }
}
