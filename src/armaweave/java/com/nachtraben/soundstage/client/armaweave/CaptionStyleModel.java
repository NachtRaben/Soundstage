package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.video.CaptionLines;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import dev.armadeus.armaweave.Canvas;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Each player's own caption style, with a preview the displays' own caption painter draws.
public final class CaptionStyleModel implements Shown.Paint {
    static final String PREVIEW_KEY = "page";
    private static final String KEY = "gui.soundstage.caption.";
    private static final String[] COLOUR_NAMES = {"white", "yellow", "green", "cyan", "blue", "magenta", "red",
            "black"};
    private static final int WALL = 0xFF14181E, BEZEL = 0xFF000000;
    private static final int[] DUSK = {0xFF2B2550, 0xFF7A3E63, 0xFFE08A5C, 0xFF3A4D6B, 0xFF1D2C45, 0xFF0F1828};

    // What a row offers: the value a choice sets, and the translation key of its name.
    public record Choice(String key, String name) {}
    public record Swatch(int rgb, String hex, String name) {}

    private static final Map<String, List<?>> OPTIONS = Map.of(
            "looks", choices(CaptionStyle.Look.values(), "look."),
            "fonts", CaptionStyle.FONTS.stream().map(font -> new Choice(font, KEY + "font." + font)).toList(),
            "edges", choices(CaptionStyle.Edge.values(), "edge."),
            "positions", choices(CaptionStyle.Position.values(), "position."),
            "tags", choices(CaptionStyle.SoundTags.values(), "sound_tags."),
            "colours", swatches());

    private final PagePos display;
    private final Runnable back;
    @Setter
    private PageHost host = PageHost.GAME;

    private final PageWorld game;

    public CaptionStyleModel(PageWorld game, PagePos display, Runnable back) {
        this.game = game;
        this.display = display;
        this.back = back;
    }

    private static List<Choice> choices(Enum<?>[] values, String prefix) {
        List<Choice> out = new ArrayList<>();
        for (Enum<?> value : values) {
            out.add(new Choice(value.name(), KEY + prefix + value.name().toLowerCase(Locale.ROOT)));
        }
        return List.copyOf(out);
    }

    private static List<Swatch> swatches() {
        List<Swatch> out = new ArrayList<>();
        for (int i = 0; i < CaptionStyle.COLOURS.size(); i++) {
            int rgb = CaptionStyle.COLOURS.get(i);
            out.add(new Swatch(rgb, CaptionStyle.hex(rgb), KEY + "colour." + COLOUR_NAMES[i]));
        }
        return List.copyOf(out);
    }

    public void attached(Shown view) {
        view.paint("caption-preview", this);
        game.showCaptionSample(display);
    }

    public void closed() { game.hideCaptionSample(display); }
    public Map<String, List<?>> getOptions() { return OPTIONS; }
    public CaptionStyle getStyle() { return SoundstageAppearance.get().captionStyle(); }

    // The ready look these settings are exactly, or empty when the player has made their own.
    public String getLook() {
        CaptionStyle.Look look = getStyle().look();
        return look == null ? "" : look.name();
    }

    @UiAction
    public void look(String key) {
        for (CaptionStyle.Look look : CaptionStyle.Look.values()) {
            if (look.name().equals(key)) SoundstageAppearance.get().setCaptionStyle(look.style());
        }
    }

    // One setting changed, by its name in CaptionStyle; the style keeps every value in its bounds.
    @UiAction
    public void set(String what, String value) {
        CaptionStyle s = getStyle();
        SoundstageAppearance.get().setCaptionStyle(switch (what) {
            case "font" -> CaptionStyle.FONTS.contains(value) ? s.withFont(value) : s;
            case "size" -> s.withSize(whole(value));
            case "textRgb" -> s.withTextRgb(CaptionStyle.parseHex(value, s.textRgb()));
            case "textOpacity" -> s.withTextOpacity(whole(value));
            case "edge" -> s.withEdge(named(CaptionStyle.Edge.values(), value, s.edge()));
            case "boxRgb" -> s.withBoxRgb(CaptionStyle.parseHex(value, s.boxRgb()));
            case "boxOpacity" -> s.withBoxOpacity(whole(value));
            case "windowRgb" -> s.withWindowRgb(CaptionStyle.parseHex(value, s.windowRgb()));
            case "windowOpacity" -> s.withWindowOpacity(whole(value));
            case "position" -> s.withPosition(named(CaptionStyle.Position.values(), value, s.position()));
            case "lines" -> s.withLines(whole(value));
            case "soundTags" -> s.withSoundTags(named(CaptionStyle.SoundTags.values(), value, s.soundTags()));
            case "fade" -> s.withFade(Boolean.parseBoolean(value));
            default -> s;
        });
    }

    private static int whole(String value) { return (int) Math.round(Double.parseDouble(value)); }

    private static <E extends Enum<E>> E named(E[] values, String key, E fallback) {
        for (E value : values) if (value.name().equalsIgnoreCase(key)) return value;
        return fallback;
    }

    @UiAction
    public void reset() { SoundstageAppearance.get().setCaptionStyle(CaptionStyle.TODAY); }

    @UiAction
    public void close() {
        host.leave(() -> {
            if (back != null) back.run();
            else game.closeScreen();
        });
    }

    // A 16:9 display showing a wide film, its caption painted as the displays paint theirs and placed as they place it.
    @Override
    public void paint(Canvas c, Map<String, Object> values, float x, float y, float w, float h) {
        c.fillRect(x, y, w, h, WALL);
        float dw = Math.min(w * 0.96f, h * 0.96f * 16 / 9), dh = dw * 9 / 16;
        float dx = x + (w - dw) / 2, dy = y + (h - dh) / 2;
        c.fillRect(dx, dy, dw, dh, BEZEL);
        float ph = dw / 2.39f, py = dy + (dh - ph) / 2;
        int bands = 64;
        for (int i = 0; i < bands; i++) {
            float at = i / (float) (bands - 1) * (DUSK.length - 1);
            int from = DUSK[(int) Math.floor(at)], to = DUSK[Math.min(DUSK.length - 1, (int) Math.floor(at) + 1)];
            c.fillRect(dx, py + ph * i / bands, dw, ph / bands + 0.5f, mix(from, to, at - (float) Math.floor(at)));
        }
        CaptionStyle style = getStyle();
        float lineH = Math.max(ph / (float) style.linesPerPicture(), 1f);
        float perUnit = lineH / game.fontLineHeight();
        int maxUnits = Math.max(20, (int) (0.9f * dw / perUnit));
        PageWorld.Caption shown = game.caption(PREVIEW_KEY, maxUnits, style);
        if (shown == null) return;
        float margin = ph * 0.07f;
        float stack = shown.lines() * CaptionLines.LINE_UNITS * perUnit;
        float stackBottom = switch (style.position()) {
            case FOOT -> dy + dh - margin;
            case INSIDE -> py + ph - margin;
            case TOP -> dy + margin + stack;
        };
        float qw = shown.widthUnits() * perUnit, qh = shown.heightUnits() * perUnit;
        float bottom = stackBottom + shown.footUnits() * perUnit;
        c.image(shown.src(), dx + (dw - qw) / 2, bottom - qh, qw, qh);
    }

    private static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }
}
