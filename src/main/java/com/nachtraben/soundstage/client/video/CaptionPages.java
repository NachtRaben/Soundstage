package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.CaptionLines;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import com.nachtraben.soundstage.core.video.RecentlyUsed;
import dev.armadeus.armalib.ui.surface.WorldSurface;
import dev.armadeus.armaweave.embed.ElementBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Each display's caption as an ArmaWeave page, one per receiver and display size, drawn over the picture.
public final class CaptionPages {
    static final float TEXELS_PER_BLOCK = 256f;
    static final float MIN_TEXELS_PER_UNIT = 12f;
    static final float MAX_TEXELS_PER_UNIT = 32f;
    static final int MAX_SIDE = 4096;
    static final long MAX_TEXELS = 2_500_000L;
    static final float PREVIEW_TEXELS_PER_UNIT = 10f;
    static final int PREVIEW_SIDE = 2048;
    // Layout in CSS px at four to a font unit, so a 9-unit em is laid out at 36 px and never rounds to a pixel.
    static final float CSS_PER_UNIT = 4f;
    static final float MARGIN_UNITS = 1f;
    static final float SLACK_UNITS = 2f;
    static final long IDLE_RELEASE_NANOS = 10_000_000_000L;
    // A changed model is laid out on the engine's side; a few frames' repaints cover its arrival.
    static final int REPAINT_FRAMES = 10;
    static final String PAGE = "display-caption.html";

    private static final Map<BlockPos, String> SAMPLES = new ConcurrentHashMap<>();
    // Pages in all, as their textures hold them; the least recently asked goes first, never one asked within a second.
    static final long ALL_BYTES = 64L * 1024 * 1024;
    static final long IN_USE_NANOS = 1_000_000_000L;
    private static final RecentlyUsed<String, Page> PAGES = new RecentlyUsed<>(ALL_BYTES, Page::bytes,
            (key, page) -> page.close());

    // The caption as the page holds it, in the game font's units; lines is its height in full-size lines, and u0 and
    // v0 are where the painted part starts.
    public record Shown(ResourceLocation texture, float widthUnits, float heightUnits, float footUnits, float lines,
                        float u0, float v0) {
    }

    private CaptionPages() {
    }

    public static float texelsPerUnit(float blocksPerUnit, float widthUnits, float heightUnits) {
        float u = Math.max(MIN_TEXELS_PER_UNIT, Math.min(MAX_TEXELS_PER_UNIT, TEXELS_PER_BLOCK * blocksPerUnit));
        u = Math.round(u * 4) / 4f;
        while (u > 1 && (widthUnits * u > MAX_SIDE
                || (long) (widthUnits * u) * (long) (heightUnits * u) > MAX_TEXELS)) {
            u -= 0.25f;
        }
        return u;
    }

    public static @Nullable Shown request(String key, String text, int maxUnits, float blocksPerUnit,
                                          CaptionStyle style) {
        float w = width(maxUnits), h = height(style);
        return ask(key, text, maxUnits, texelsPerUnit(blocksPerUnit, w, h), style);
    }

    public static @Nullable Shown preview(String key, String text, int maxUnits, CaptionStyle style) {
        float u = PREVIEW_TEXELS_PER_UNIT;
        while (u > 2 && width(maxUnits) * u > PREVIEW_SIDE) u -= 0.5f;
        return ask("preview/" + key, text, maxUnits, u, style);
    }

    // Two short lines and a sound description, in the player's language, for the style page and its display.
    public static String sampleText() {
        return Component.translatable("gui.soundstage.caption.sample.tag").getString() + "\n"
                + Component.translatable("gui.soundstage.caption.sample.line1").getString() + "\n"
                + Component.translatable("gui.soundstage.caption.sample.line2").getString();
    }

    public static void showSample(BlockPos display, String text) {
        SAMPLES.put(display.immutable(), text);
    }

    public static void hideSample(BlockPos display) {
        SAMPLES.remove(display);
    }

    public static @Nullable String sample(BlockPos display) {
        return SAMPLES.isEmpty() ? null : SAMPLES.get(display);
    }

    public static void tick() {
        PAGES.dropIdle(System.nanoTime(), IDLE_RELEASE_NANOS);
    }

    public static void clear() {
        PAGES.clear();
        SAMPLES.clear();
    }

    private static float width(int maxUnits) {
        return maxUnits + 2 * (CaptionLines.PAD_UNITS + CaptionLines.WINDOW_UNITS + MARGIN_UNITS + SLACK_UNITS);
    }

    private static float height(CaptionStyle style) {
        return style.lines() * CaptionLines.LINE_UNITS + 2 * (CaptionLines.WINDOW_UNITS + MARGIN_UNITS);
    }

    private static @Nullable Shown ask(String key, String text, int maxUnits, float u, CaptionStyle style) {
        long now = System.nanoTime();
        Page page = PAGES.use(key, k -> new Page(), now);
        long before = page.bytes();
        Shown shown = page.want(text, maxUnits, u, style);
        if (page.bytes() != before) PAGES.trim(now, IN_USE_NANOS);
        return shown;
    }

    // The page wraps and measures the cue in the font it draws; each layout is read back by its generation's ids, so a
    // crop always matches the frame on show. A cue taller than the style allows is laid out again a tenth smaller.
    private static final class Page {
        final CaptionPageModel model = new CaptionPageModel();
        final PageTexture page = new PageTexture("caption_page");
        @Nullable String text;
        @Nullable CaptionStyle style;
        float widthUnits, heightUnits, texelsPerUnit;
        int maxUnits, fresh, tenths, generation, settled = -1, readGeneration = -1;
        long readFrame = -1;
        boolean fitting;
        String capId = "", bodyId = "", settledCapId = "";
        @Nullable Shown read;

        long bytes() {
            if (page.surface() == null) return 0;
            return 4L * (long) (widthUnits * texelsPerUnit) * (long) (heightUnits * texelsPerUnit);
        }

        @Nullable Shown want(String text, int maxUnits, float u, CaptionStyle style) {
            float w = width(maxUnits), h = height(style);
            if (page.surface() == null || w != widthUnits || h != heightUnits || u != texelsPerUnit) {
                close();
                page.open(PAGE, model, w * CSS_PER_UNIT, h * CSS_PER_UNIT, u / CSS_PER_UNIT, true);
                widthUnits = w;
                heightUnits = h;
                texelsPerUnit = u;
                this.text = null;
                settled = -1;
            }
            if (!text.equals(this.text) || !style.equals(this.style) || maxUnits != this.maxUnits) {
                this.text = text;
                this.style = style;
                this.maxUnits = maxUnits;
                lay(CaptionLines.FULL_TENTHS);
            }
            WorldSurface surface = page.surface();
            if (fresh > 0) {
                fresh--;
                surface.repaint();
            }
            page.seen(w * h * CSS_PER_UNIT * CSS_PER_UNIT);
            ResourceLocation id = page.id();
            if (id == null) return null;
            // The boxes change only with a newly shown frame or a new layout, so an idle caption reads nothing.
            long frame = surface.composites();
            if (read != null && frame == readFrame && generation == readGeneration) return read;
            ElementBox body = surface.find(bodyId);
            if (body != null) {
                int next = CaptionLines.nextTenths(tenths, body.height(),
                        CaptionPageModel.allowedHeight(style, CSS_PER_UNIT));
                if (next != tenths) {
                    lay(next);
                } else if (fitting) {
                    fitting = false;
                    settled = generation;
                    settledCapId = capId;
                }
            }
            ElementBox cap = surface.find(fitting ? settledCapId : capId);
            read = cap == null || settled < 0 ? new Shown(id, w, h, 0, 0, 0.5f, 1f) : shown(id, cap, w, h, style);
            readFrame = frame;
            readGeneration = generation;
            return read;
        }

        private void lay(int tenths) {
            this.tenths = tenths;
            generation++;
            capId = CaptionPageModel.capId(generation);
            bodyId = CaptionPageModel.bodyId(generation);
            fitting = true;
            model.set(CaptionLines.paragraphs(text, style), tenths, style, CSS_PER_UNIT, MARGIN_UNITS, maxUnits,
                    generation);
            page.surface().publish();
            fresh = REPAINT_FRAMES;
        }

        // The crop around the caption as the page laid it out, in the game font's units: never narrower than it drew.
        private Shown shown(ResourceLocation id, ElementBox cap, float w, float h, CaptionStyle style) {
            float window = style.windowOpacity() > 0 ? CaptionLines.WINDOW_UNITS : 0;
            float pageW = w * CSS_PER_UNIT, pageH = h * CSS_PER_UNIT;
            float half = Math.max(pageW / 2 - cap.x(), cap.x() + cap.width() - pageW / 2)
                    + (MARGIN_UNITS + SLACK_UNITS) * CSS_PER_UNIT;
            float lines = (cap.height() / CSS_PER_UNIT - 2 * window) / CaptionLines.LINE_UNITS;
            if (lines <= 0) return new Shown(id, w, h, 0, 0, 0.5f, 1f);
            float foot = (pageH - cap.y() - cap.height()) / CSS_PER_UNIT + window;
            float u0 = Math.max(0, 0.5f - half / pageW);
            float v0 = Math.max(0, (cap.y() - MARGIN_UNITS * CSS_PER_UNIT) / pageH);
            return new Shown(id, w, h, foot, lines, u0, v0);
        }

        void close() {
            page.close();
            read = null;
            settled = -1;
        }
    }
}
