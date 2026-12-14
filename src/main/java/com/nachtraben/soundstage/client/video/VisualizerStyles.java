package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.config.SoundstageAppearance;

import java.util.List;
import java.util.Locale;

public final class VisualizerStyles {

    public static final String CARD = "card";
    public static final String RANDOM = "random";
    public static final String RANDOM_TRACK = "random_track";
    static final String OLD_SCENES = "visualizers:";

    private VisualizerStyles() {}

    public static boolean isRandom(String style) {
        return RANDOM.equals(style) || RANDOM_TRACK.equals(style);
    }

    public static List<Addons.Visual> scenes() {
        return Addons.visualizers();
    }

    public static Addons.Visual scene(String style) {
        if (style == null) return null;
        for (Addons.Visual visual : Addons.visualizers()) {
            if (visual.key().equals(style)) return visual;
        }
        return null;
    }

    private record Chosen(String setting, List<Addons.Visual> scenes, String style) {}

    private static volatile Chosen chosen;

    // Asked by every display block each frame, so it is worked out again only when the setting or add-ons change.
    public static String chosen() {
        String setting = SoundstageAppearance.get().cardStyle();
        List<Addons.Visual> scenes = scenes();
        Chosen last = chosen;
        if (last != null && last.setting() == setting && last.scenes() == scenes) return last.style();
        String style = normalise(setting);
        if (!CARD.equals(style)) {
            if (isRandom(style) ? scenes.isEmpty() : scene(style) == null) style = CARD;
        }
        chosen = new Chosen(setting, scenes, style);
        return style;
    }

    static String normalise(String style) {
        if (style == null || style.isBlank()) return CARD;
        String s = style.strip();
        if (s.indexOf(':') >= 0) return s;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.equals(CARD) || isRandom(lower)) return lower;
        return OLD_SCENES + lower;
    }
}
