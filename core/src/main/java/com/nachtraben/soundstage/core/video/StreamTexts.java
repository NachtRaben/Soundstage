package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.hls.HlsRendition;

import java.util.ArrayList;
import java.util.List;

// A stream's own text tracks as a subtitle choice: keys t:<n> in the playlist's order, Auto by the films' rule.
public final class StreamTexts {

    public static final String PREFIX = "t:";

    private StreamTexts() {
    }

    public static List<SubtitleChoice.Option> options(List<HlsRendition> texts) {
        List<SubtitleChoice.Option> options = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            HlsRendition text = texts.get(i);
            String name = SubtitleChoice.cleanTitle(text.name());
            String label = name.isEmpty() ? SubtitleChoice.mediaLabel(text.language(), null, text.forced()) : name;
            options.add(new SubtitleChoice.Option(PREFIX + i, label));
        }
        return options;
    }

    public static String autoKey(List<HlsRendition> texts, String playerLanguage) {
        return SubtitleChoice.autoIndex(texts.size(), i -> texts.get(i).language(), i -> texts.get(i).isDefault(),
                i -> texts.get(i).forced(), playerLanguage).map(i -> PREFIX + i).orElse(null);
    }

    public static int indexOf(String key) {
        if (key == null || !key.startsWith(PREFIX)) return -1;
        try {
            return Math.max(-1, Integer.parseInt(key.substring(PREFIX.length())));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
