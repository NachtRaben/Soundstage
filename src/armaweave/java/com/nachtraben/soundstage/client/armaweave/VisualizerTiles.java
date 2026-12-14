package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.video.VisualizerStyles;
import dev.armadeus.armaweave.Canvas;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// One tile per style, the receiver's own card in it: hovered and chosen tiles step live, the rest keep a still.
// The canvas names its receiver, so any model's painter draws any page's tiles; the models hold the cards.
public final class VisualizerTiles implements Shown.Paint {
    static final int CARD_HEIGHT = 144;
    static final long TILE_STEP_NANOS = 100_000_000L;
    static final int STILL_STEPS = 10;

    public record Tile(String key, String name, boolean selected) {}

    private record Read(String id, PagePos pos) {}

    private static volatile String pointed = "";

    private final PageWorld game;
    private volatile Read read = new Read("", null);

    VisualizerTiles(PageWorld game) {
        this.game = game;
    }

    static List<Tile> tiles(PageWorld game) {
        String chosen = VisualizerStyles.chosen();
        List<Tile> out = new ArrayList<>();
        for (PageWorld.Choice row : game.visualizers()) {
            out.add(new Tile(row.key(), row.label(), row.key().equals(chosen)));
        }
        return out;
    }

    static boolean live(String key, String pointed, String chosen) {
        return key.equals(pointed) || key.equals(chosen);
    }

    static void pointAt(String key) {
        pointed = key == null ? "" : key;
    }

    // The next tile's enter can come before this one's leave, which then leaves the pointer where it is.
    static void pointOff(String key) {
        if (pointed.equals(key)) pointed = "";
    }

    static String pointed() {
        return pointed;
    }

    // Every tile of a list names the same receiver, so its id is read once, not on each tile each frame.
    private PagePos receiverOf(Object id) {
        if (!(id instanceof String text)) return null;
        Read last = read;
        if (!text.equals(last.id())) read = last = new Read(text, PagePos.of(text));
        return last.pos();
    }

    // A host that cannot tell which tile is hovered steps the chosen one live instead.
    @Override
    public void paint(Canvas c, Map<String, Object> values, float x, float y, float w, float h) {
        PagePos pos = receiverOf(values.get("data-receiver"));
        Object style = values.get("data-style");
        if (pos == null || !(style instanceof String key) || key.isEmpty()) {
            c.fillRoundRect(x, y, w, h, 2, 0xFF1B232C);
            return;
        }
        boolean live = live(key, pointed, VisualizerStyles.chosen());
        String card = game.card(pos, key, CARD_HEIGHT, TILE_STEP_NANOS, live ? 0 : STILL_STEPS);
        if (card == null) {
            c.fillRoundRect(x, y, w, h, 2, 0xFF1B232C);
            return;
        }
        c.image(card, x, y, w, h, "cover", 2);
    }
}
