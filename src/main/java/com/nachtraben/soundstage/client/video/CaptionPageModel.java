package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.CaptionLines;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.nachtraben.soundstage.client.video.PageCss.colour;
import static com.nachtraben.soundstage.client.video.PageCss.opacity;
import static com.nachtraben.soundstage.client.video.PageCss.px;

// What a display's caption page shows: its lines, each with its box and the copies that draw the style's edge.
@Getter
public final class CaptionPageModel {
    private static final Map<String, String> FAMILIES = Map.of(
            CaptionStyle.NOTO_SANS, "Noto Sans, sans-serif",
            CaptionStyle.ATKINSON, "Atkinson Hyperlegible, sans-serif",
            CaptionStyle.NOTO_SERIF, "Noto Serif, serif",
            CaptionStyle.NOTO_SANS_MONO, "Noto Sans Mono, monospace");

    // The CSS font-family for a caption style, ending in a generic family for the page to fall back on.
    public static String family(String style) {
        return FAMILIES.getOrDefault(style, FAMILIES.get(CaptionStyle.NOTO_SANS));
    }

    public record Edge(String left, String top, String colour) {
    }

    public record Run(String text, String colour, String slant) {
    }

    // A cue line as the page wraps it: the copies behind it share its width, so they break where it breaks.
    public record Line(String text, List<Run> runs, String box, String boxOpacity, String width, String layerLeft,
                       List<Edge> edges) {
    }

    private String capId = "cap-0";
    private String bodyId = "body-0";
    private String font = "Noto Sans";
    private String window = "transparent";
    private String windowPad = "0px";
    private String lineHeight = "0px";
    private String fontSize = "0px";
    private String pad = "0px";
    private String boxPad = "0px";
    private String bottom = "0px";
    private String maxHeight = "0px";
    private List<Line> lines = List.of();

    // The cue at tenths of full size, wrapped by the page at maxUnits of text; generation names this layout's boxes.
    void set(List<CaptionLines.Line> cue, int tenths, CaptionStyle style, float cssPerUnit, float marginUnits,
             int maxUnits, int generation) {
        float shrink = tenths / 10f;
        capId = capId(generation);
        bodyId = bodyId(generation);
        font = family(style.font());
        window = style.windowOpacity() > 0 ? colour(style.windowArgb()) : "transparent";
        windowPad = px(style.windowOpacity() > 0 ? CaptionLines.WINDOW_UNITS * cssPerUnit : 0);
        float textPerUnit = cssPerUnit * shrink;
        lineHeight = px(CaptionLines.LINE_UNITS * textPerUnit);
        fontSize = px(CaptionLines.EM_UNITS * textPerUnit);
        float padPx = CaptionLines.PAD_UNITS * textPerUnit;
        pad = "0 " + px(padPx);
        // Taller than any face's glyph box; the layer clips it to the line, so each box fills its line exactly.
        boxPad = px(CaptionLines.EM_UNITS * textPerUnit * 0.3f) + " " + px(padPx);
        bottom = px(marginUnits * cssPerUnit);
        maxHeight = px(allowedHeight(style, cssPerUnit));
        float width = maxUnits * cssPerUnit + 2 * padPx;
        String text = colour(style.textArgb());
        int dimAlpha = Math.round(CaptionStyle.alpha(style.textOpacity()) * CaptionLines.DIM_ALPHA);
        int dimArgb = style.textRgb() | dimAlpha << 24;
        String dim = colour(dimArgb);
        String box = colour(0xFF000000 | style.boxArgb());
        String boxOpacity = style.boxOpacity() > 0 ? opacity(style.boxArgb() >>> 24) : "0";
        List<Edge> edges = edges(style, CaptionLines.EM_UNITS * textPerUnit, width);
        List<Line> out = new ArrayList<>();
        for (CaptionLines.Line line : cue) {
            List<Run> runs = new ArrayList<>();
            for (CaptionLines.Run run : line.runs()) {
                runs.add(new Run(run.text(), run.tag() ? dim : text, run.tag() ? "italic" : "normal"));
            }
            boolean blank = runs.isEmpty();
            out.add(new Line(line.text(), runs, box, blank ? "0" : boxOpacity, px(width), px(-width / 2),
                    blank ? List.of() : edges));
        }
        lines = List.copyOf(out);
    }

    // The tallest the cue's lines may stand on the page, in CSS px: the style's line count at full size.
    static float allowedHeight(CaptionStyle style, float cssPerUnit) {
        return style.lines() * CaptionLines.LINE_UNITS * cssPerUnit;
    }

    static String capId(int generation) {
        return "cap-" + generation;
    }

    static String bodyId(int generation) {
        return "body-" + generation;
    }

    // The painted edge of each style as offset copies of the line behind it, sized to the em.
    private static List<Edge> edges(CaptionStyle style, float em, float width) {
        float opacity = style.textOpacity() / 100f;
        String dark = colour(Math.round(235 * opacity) << 24);
        String light = colour(Math.round(102 * opacity) << 24 | 0xFFFFFF);
        List<Edge> edges = new ArrayList<>();
        switch (style.edge()) {
            case OUTLINE -> {
                for (int i = 0; i < 12; i++) {
                    double a = Math.PI * 2 * i / 12;
                    edges.add(edge(width, (float) Math.cos(a) * 0.06f * em, (float) Math.sin(a) * 0.06f * em, dark));
                }
            }
            case SHADOW -> {
                String soft = colour(Math.round(90 * opacity) << 24);
                for (float d : new float[]{0.05f, 0.07f, 0.09f}) edges.add(edge(width, d * em, d * em, soft));
            }
            case RAISED -> {
                edges.add(edge(width, -0.04f * em, -0.04f * em, light));
                edges.add(edge(width, 0.06f * em, 0.06f * em, dark));
            }
            case DEPRESSED -> {
                edges.add(edge(width, 0.04f * em, 0.04f * em, light));
                edges.add(edge(width, -0.06f * em, -0.06f * em, dark));
            }
            default -> {
            }
        }
        return List.copyOf(edges);
    }

    private static Edge edge(float width, float dx, float dy, String colour) {
        return new Edge(px(-width / 2 + dx), px(dy), colour);
    }
}
