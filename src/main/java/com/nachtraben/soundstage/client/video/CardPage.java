package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.NowPlayingCardPainter;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armalib.ui.surface.WorldSurface;
import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.nachtraben.soundstage.client.video.PageCss.colour;
import static com.nachtraben.soundstage.client.video.PageCss.px;

// The plain now-playing card's text, cover and labels as an ArmaWeave page, drawn over the card's GPU scene by the
// compose pass. Cards of one receiver at one size and layout show the same text, so they share one page.
public final class CardPage {
    private static final String PAGE = "card.html";
    static final String BARE_BACKGROUND = "background: #0b1016;";
    private static final Map<Key, CardPage> SHARED = new HashMap<>();
    private final Model model = new Model();
    private final Key key;
    private final PageTexture page = new PageTexture("card_page");
    private final WorldSurface surface;
    private int users;
    private @Nullable NowPlayingCardPainter.Shown shown;
    private String art = "";
    private String back = "";

    public record Key(BlockPos receiver, int width, int height, boolean scene) {}

    public record Picture(String style, String src) {}

    public record Box(String style) {}

    public record Text(String style, List<Line> items) {}

    // One item of a column: its own style, the clamp on its text, an optional leading dot and a tail kept whole.
    public record Line(String style, String dot, String clamp, String text, String tail) {}

    @Getter
    public static final class Model {
        String back = "";
        List<Picture> pictures = List.of();
        List<Box> boxes = List.of();
        List<Text> texts = List.of();
    }

    private CardPage(Key key) {
        this.key = key;
        // Mip levels only where the page itself is drawn in the world; over a scene the composed card carries them.
        surface = page.open(PAGE, model, key.width(), key.height(), 1f, !GpuCompose.available());
    }

    static CardPage acquire(Key key) {
        CardPage page = SHARED.computeIfAbsent(key, CardPage::new);
        page.users++;
        return page;
    }

    Key key() {
        return key;
    }

    void show(NowPlayingCardPainter.Shown shown, String art) {
        String back = GpuCompose.available() ? "" : BARE_BACKGROUND;
        if (shown.equals(this.shown) && art.equals(this.art) && back.equals(this.back)) return;
        this.shown = shown;
        this.art = art;
        this.back = back;
        // A host texture: the artwork cache holds the cover as a game texture, which the image store cannot serve.
        fill(model, shown, art.isEmpty() ? "" : "mc:art:" + art, back);
        surface.publish();
        surface.repaint();
    }

    static void fill(Model model, NowPlayingCardPainter.Shown shown, String picture, String back) {
        List<Picture> pictures = new ArrayList<>();
        for (NowPlayingCardPainter.Picture p : shown.pictures()) {
            String style = rect(p.x(), p.y(), p.width(), p.height()) + radius(p.radius());
            pictures.add(p.placeholder() ? new Picture(style + placeholder(p), "icon:music")
                    : new Picture(style, picture));
        }
        List<Box> boxes = new ArrayList<>();
        for (NowPlayingCardPainter.Box b : shown.boxes()) {
            String style = rect(b.x(), b.y(), b.width(), b.height()) + radius(b.radius());
            if (b.fill() != 0) style += "background: " + colour(b.fill()) + "; ";
            if (b.borderWidth() > 0) style += "border: " + px(b.borderWidth()) + " solid " + colour(b.border()) + "; ";
            boxes.add(new Box(style));
        }
        List<Text> texts = new ArrayList<>();
        for (NowPlayingCardPainter.TextBlock t : shown.texts()) {
            List<Line> items = new ArrayList<>();
            for (NowPlayingCardPainter.Item i : t.items()) {
                if (!i.text().isEmpty()) items.add(line(i, t.align()));
            }
            if (items.isEmpty()) continue;
            texts.add(new Text(rect(t.x(), t.top(), t.width(), t.height()) + "justify-content: " + place(t.place())
                    + "; text-align: " + align(t.align()) + "; ", List.copyOf(items)));
        }
        model.back = back;
        model.pictures = List.copyOf(pictures);
        model.boxes = List.copyOf(boxes);
        model.texts = List.copyOf(texts);
    }

    // The page's picture once it has drawn, for the compose pass to lay over the scene; null until then.
    @Nullable StreamingTexture texture() {
        return page.texture();
    }

    void seen() {
        page.seen(key.width() * (float) key.height());
    }

    long composites() {
        return page.composites();
    }

    // The page drawn on its own, where pictures cannot be drawn on the GPU.
    @Nullable ClientVideoReceivers.Frame frame() {
        seen();
        ResourceLocation id = page.id();
        return id == null ? null : new ClientVideoReceivers.Frame(id, key.width(), key.height(), Long.MIN_VALUE);
    }

    void release() {
        if (--users > 0) return;
        SHARED.remove(key);
        page.close();
    }

    // The same note as the receiver page's, centred at half the square's size; the engine draws it in the text colour.
    private static String placeholder(NowPlayingCardPainter.Picture p) {
        float note = Math.min(p.width(), p.height()) * 0.5f;
        return "background: " + colour(NowPlayingCardPainter.PLACEHOLDER_FILL) + "; color: "
                + colour(NowPlayingCardPainter.PLACEHOLDER_INK) + "; padding: " + px((p.height() - note) / 2) + " "
                + px((p.width() - note) / 2) + "; ";
    }

    // One line is a flex row, so a tail and a dot keep their place beside an ellipsized text; more lines are clamped.
    private static Line line(NowPlayingCardPainter.Item i, NowPlayingCardPainter.Align align) {
        String style = "font-size: " + px(i.size()) + "; line-height: " + px(i.lineHeight()) + "; color: "
                + colour(i.argb()) + "; ";
        String dot = "display: none;";
        if (i.dotArgb() != 0) {
            dot = "width: " + px(i.dot()) + "; height: " + px(i.dot()) + "; margin-right: " + px(i.dot() * 0.6f)
                    + "; background: " + colour(i.dotArgb()) + ";";
        }
        if (i.maxLines() <= 1) {
            return new Line(style + "display: flex; align-items: center; white-space: nowrap; justify-content: "
                    + flexAlign(align) + ";", dot, "flex: 0 1 auto; min-width: 0; overflow: hidden; "
                    + "text-overflow: ellipsis;", i.text(), i.tail());
        }
        return new Line(style, dot, "display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: "
                + i.maxLines() + "; line-clamp: " + i.maxLines() + "; overflow: hidden; overflow-wrap: break-word;",
                i.text(), i.tail());
    }

    private static String place(NowPlayingCardPainter.Place place) {
        return switch (place) {
            case TOP -> "flex-start";
            case MIDDLE -> "center";
            case BOTTOM -> "flex-end";
        };
    }

    private static String align(NowPlayingCardPainter.Align align) {
        return switch (align) {
            case START -> "left";
            case CENTRE -> "center";
            case END -> "right";
        };
    }

    private static String flexAlign(NowPlayingCardPainter.Align align) {
        return switch (align) {
            case START -> "flex-start";
            case CENTRE -> "center";
            case END -> "flex-end";
        };
    }

    private static String rect(float x, float y, float w, float h) {
        return "left: " + px(x) + "; top: " + px(y) + "; width: " + px(w) + "; height: " + px(h) + "; ";
    }

    private static String radius(float r) {
        return r > 0 ? "border-radius: " + px(r) + "; " : "";
    }
}
