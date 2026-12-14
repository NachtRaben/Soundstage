package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.TrackTime;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationPalette;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class NowPlayingCardPainter {

    public static final int BARS = 48;

    public static final double MIN_ASPECT = 4.0 / 3.0;
    public static final double MAX_ASPECT = 21.0 / 9.0;
    public static final double MIN_PORTRAIT_ASPECT = 9.0 / 16.0;

    private static final double MAX_ART_ASPECT = 16.0 / 9.0;
    private static final double MIN_TEXT_WIDTH = 0.62;
    private static final int TOP_DARKNESS = 150;
    private static final int BOTTOM_DARKNESS = 205;
    private static final int PLAIN_TOP = 0xFF1B2735;
    private static final int PLAIN_BOTTOM = 0xFF0B1016;
    // The square shown for a track with no cover, and its note: opaque, so no stroke shows twice.
    public static final int PLACEHOLDER_FILL = 0xFF243244;
    public static final int PLACEHOLDER_INK = 0xFF8593A1;

    public record Background(int width, int height, int[] argb) {}

    public record Decor(String text, float x, float y, float size, int argb, boolean art, float radius) {}

    // What a page draws over the composed card, in card pixels: pictures of the cover, filled boxes and lines of text.
    public record Picture(float x, float y, float width, float height, float radius, boolean placeholder) {}

    public record Box(float x, float y, float width, float height, float radius, int fill, int border,
                      float borderWidth) {}

    public enum Align { START, CENTRE, END }

    public enum Place { TOP, MIDDLE, BOTTOM }

    // A column of text the page lays out in the face it draws: each item wrapped and ellipsized there, the column
    // aligned and placed within its box. Lines are LINE em apart, so the most an item can stand is known here.
    public record TextBlock(float x, float top, float width, float height, Align align, Place place,
            List<Item> items) {}

    // At most maxLines lines, the last ending in an ellipsis; a tail stays whole after a one-line text, and a dot of
    // dotArgb leads it when dotArgb is not zero.
    public record Item(String text, String tail, float size, int argb, int maxLines, int dotArgb, float dot) {
        static Item of(String text, float size, int argb, int maxLines) {
            return new Item(text, "", size, argb, maxLines, 0, 0);
        }

        public float lineHeight() {
            return size * LINE;
        }
    }

    public record Shown(List<Picture> pictures, List<Box> boxes, List<TextBlock> texts) {}

    // Noto Sans, which the card's page draws in: its line from ascender to descender, and the ascender, in ems.
    public static final float LINE = 1.362f;
    public static final float ASCENT = 1.069f;

    private final int width;
    private final int height;
    private final boolean portrait;
    private final float titleSize;
    private final float authorSize;
    private final float smallSize;
    private final float overlayTitleSize;

    private int barColour;
    private Background background;
    private int artWidth;
    private int artHeight;
    private String title = "";
    private String author = "";
    private String notice = "";
    private String liveLabel = "LIVE";
    private String stateLabel = "Paused";

    private BufferedImage artwork;
    private double hue = 30;
    private List<Decor> decor = List.of();
    private StationCard station;
    private Map<String, int[]> stationBoxes;

    public NowPlayingCardPainter(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException(width + "x" + height);
        this.width = width;
        this.height = height;
        this.portrait = width < height;
        // A tall card stacks its pieces, so its text is smaller against the height than a wide card's.
        this.titleSize = height * (portrait ? 0.046f : 0.075f);
        this.authorSize = height * (portrait ? 0.032f : 0.05f);
        this.smallSize = height * (portrait ? 0.025f : 0.036f);
        this.overlayTitleSize = height * 0.044f;
        setTrack("", "", null);
    }

    public static double cardAspect(int widthCells, int heightCells) {
        double aspect = widthCells / (double) Math.max(1, heightCells);
        if (aspect < 1.0) return Math.max(MIN_PORTRAIT_ASPECT, aspect);
        return Math.max(MIN_ASPECT, Math.min(MAX_ASPECT, aspect));
    }

    public static double sceneAspect(double cardAspect) {
        return Math.max(MIN_ASPECT, cardAspect);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public void setTrack(String title, String author, BufferedImage artwork) {
        BufferedImage content = artwork;
        this.artwork = artwork;
        this.hue = content == null ? 30 : averageHue(content);
        double artAspect = content == null ? 1.0
                : Math.max(1.0, Math.min(MAX_ART_ASPECT, content.getWidth() / (double) content.getHeight()));
        if (portrait) {
            artHeight = (int) Math.round(Math.min(height * 0.3, (width - 2.0 * margin()) / artAspect));
        } else {
            double room = width - 2.0 * margin() - gap() - height * MIN_TEXT_WIDTH;
            artHeight = (int) Math.round(Math.max(height * 0.2,
                    Math.min(contentBottom() - margin(), room / artAspect)));
        }
        artWidth = (int) Math.round(artHeight * artAspect);
        if (content != null) {
            BufferedImage blur = blurred(content, width / (double) height);
            int w = blur.getWidth(), h = blur.getHeight();
            background = new Background(w, h, blur.getRGB(0, 0, w, h, null, 0, w));
            barColour = tint(average(blur)).getRGB();
        } else {
            background = null;
            barColour = new Color(255, 255, 255, 110).getRGB();
        }
        this.title = title == null ? "" : title.strip();
        this.author = author == null ? "" : author.strip();
    }

    // A featured station's look in place of the card; null goes back to the card. Call after setTrack. matchArt off
    // keeps the station's own colours whatever the cover.
    public void setStation(StationNowPlaying np, StationCard.Labels labels, boolean matchArt) {
        if (np == null) {
            station = null;
            return;
        }
        station = new StationCard(width, height);
        station.set(np, artwork, labels, matchArt);
    }

    // The boxes are never changed after they are handed over, so they are kept as given.
    public void setStationBoxes(Map<String, int[]> boxes) {
        stationBoxes = boxes;
    }

    public StationPalette.Tokens stationTokens() {
        return station == null ? null : station.tokens();
    }

    public StationCard.Shown stationShown(long position) {
        return station == null ? null : station.shown(position);
    }

    public double hue() {
        return hue;
    }

    public void setLabels(String live, String state) {
        this.liveLabel = live == null || live.isBlank() ? "LIVE" : live;
        this.stateLabel = state == null || state.isBlank() ? "Paused" : state;
    }

    public void setNotice(String notice) {
        this.notice = notice == null ? "" : notice;
    }

    private String[] noticeLines() {
        return notice.split("\n");
    }

    public void setDecor(List<Decor> decor) {
        this.decor = List.copyOf(decor);
    }

    public Background background() {
        return background;
    }

    public void cardParams(CardParams p, double[] bars, long position, long duration, boolean stream) {
        if (station != null) {
            station.params(p, bars, position, stationBoxes);
            return;
        }
        p.set(CardParams.MODE, CardParams.MODE_CARD);
        p.set(CardParams.FLAGS, (background != null ? CardParams.FLAG_ART : 0) | (stream ? CardParams.FLAG_STREAM : 0));
        p.set(CardParams.WIDTH, width);
        p.set(CardParams.HEIGHT, height);
        int left = margin(), right = width - margin();
        p.set(CardParams.BAR_LEFT, left);
        p.set(CardParams.BAR_RIGHT, right);
        p.set(CardParams.BARS_TOP, barsTop());
        p.set(CardParams.BARS_BOTTOM, barsBottom());
        p.colour(CardParams.BAR_RG, barColour);
        p.set(CardParams.DARKNESS, TOP_DARKNESS << 8 | BOTTOM_DARKNESS);
        p.colour(CardParams.PLAIN_TOP_RG, PLAIN_TOP);
        p.colour(CardParams.PLAIN_BOTTOM_RG, PLAIN_BOTTOM);
        float maxHeight = barsBottom() - barsTop();
        for (int i = 0; i < BARS; i++) {
            double h = bars != null && i < bars.length ? Math.max(0, Math.min(1, bars[i])) : 0;
            float barHeight = (float) Math.max(height * 0.004, h * maxHeight);
            p.set(CardParams.BAR_HEIGHTS + i, Math.round(barHeight * 16));
        }
        p.set(CardParams.PROGRESS_Y, progressY());
        p.set(CardParams.PROGRESS_H, progressHeight());
        double fraction = duration > 0 ? Math.max(0, Math.min(1, position / (double) duration)) : 0;
        p.set(CardParams.PROGRESS_FILLED, stream ? 0 : (int) Math.round((right - left) * fraction));
    }

    public void sceneParams(CardParams p, long position, long duration, boolean stream) {
        p.set(CardParams.FLAGS, (background != null ? CardParams.FLAG_ART : 0) | (stream ? CardParams.FLAG_STREAM : 0));
        p.colour(CardParams.PLAIN_TOP_RG, PLAIN_TOP);
        p.colour(CardParams.PLAIN_BOTTOM_RG, PLAIN_BOTTOM);
        p.set(CardParams.WIDTH, width);
        p.set(CardParams.HEIGHT, height);
        int m = overlayMargin();
        p.set(CardParams.OVERLAY_TOP, overlayTop());
        p.set(CardParams.OVERLAY_MARGIN, m);
        p.set(CardParams.OVERLAY_BAR_Y, overlayBarY());
        p.set(CardParams.OVERLAY_BAR_H, overlayBarHeight());
        int filled = stream || duration <= 0 ? 0
                : (int) Math.round((width - 2 * m) * Math.max(0, Math.min(1, position / (double) duration)));
        p.set(CardParams.OVERLAY_FILLED, filled);
    }

    // The plain card's text, cover and labels where the card's layout puts them, for a page to draw over the scene.
    public Shown shown(boolean scene, long position, long duration, boolean stream, boolean paused) {
        List<Picture> pictures = new ArrayList<>();
        List<Box> boxes = new ArrayList<>();
        List<TextBlock> texts = new ArrayList<>();
        if (scene) {
            int m = overlayMargin(), thumb = thumbSize(), thumbY = thumbY();
            cover(m, thumbY, thumb, thumb, height * 0.0075f, 0, 0, pictures, boxes);
            float x = m + thumb + height * 0.03f;
            float room = Math.max(10, width * 0.66f - m - thumb);
            texts.add(new TextBlock(x, thumbY, room, thumb, Align.START, Place.MIDDLE, List.of(
                    Item.of(title, overlayTitleSize, 0xF0FFFFFF, 1), second(paused))));
            for (Decor d : decor) decor(d, pictures, boxes, texts);
            texts.add(new TextBlock(m, thumbY, width - 2f * m, thumb, Align.END, Place.BOTTOM, List.of(
                    Item.of(sceneTime(position, duration, stream), smallSize, 0xC8FFFFFF, 1))));
            return new Shown(pictures, boxes, texts);
        }
        cover(artX(), artY(), artWidth, artHeight, height * 0.015f, 0x28FFFFFF, 1, pictures, boxes);
        List<Item> items = new ArrayList<>();
        if (!title.isEmpty()) items.add(Item.of(title, titleSize, 0xFFFFFFFF, 3));
        if (!author.isEmpty()) items.add(Item.of(author, authorSize, 0xB4FFFFFF, 1));
        if (paused) items.add(Item.of(stateLabel, smallSize, 0x8CFFFFFF, 1));
        if (!notice.isEmpty()) {
            for (String line : noticeLines()) items.add(Item.of(line, smallSize, 0xFFFFD27A, 1));
        }
        float columnWidth = Math.max(10, width - margin() - textX());
        if (portrait) {
            float top = artY() + artHeight + Math.round(height * 0.025f);
            texts.add(new TextBlock(textX(), top, columnWidth, Math.max(0, barsTop() - top), Align.CENTRE, Place.TOP,
                    List.copyOf(items)));
        } else {
            texts.add(new TextBlock(textX(), artY(), columnWidth, artHeight, Align.START, Place.MIDDLE,
                    List.copyOf(items)));
        }
        int left = margin(), right = width - margin();
        int top = progressY() + progressHeight() + Math.round(height * 0.02f);
        float row = smallSize * LINE;
        if (stream) {
            texts.add(new TextBlock(left, top, right - left, row, Align.START, Place.TOP, List.of(
                    new Item(liveLabel, "", smallSize, 0xD2FFFFFF, 1, 0xFFE5484D, height * 0.024f))));
        } else {
            texts.add(new TextBlock(left, top, right - left, row, Align.START, Place.TOP, List.of(
                    Item.of(TrackTime.format(position, duration), smallSize, 0xCDFFFFFF, 1))));
            texts.add(new TextBlock(left, top, right - left, row, Align.END, Place.TOP, List.of(
                    Item.of(TrackTime.format(duration, duration), smallSize, 0xCDFFFFFF, 1))));
        }
        return new Shown(pictures, boxes, texts);
    }

    private void decor(Decor d, List<Picture> pictures, List<Box> boxes, List<TextBlock> texts) {
        if (d.art()) {
            float r = d.radius();
            cover(d.x() - r, d.y() - r, 2 * r, 2 * r, r, 0x2EFFFFFF, height / 360f, pictures, boxes);
        } else if (d.text().isEmpty()) {
            boxes.add(new Box(d.x(), d.y(), d.size(), 1, 0, d.argb(), 0, 0));
        } else {
            // A label's y is its baseline, which lies an ascender below the top of a Noto Sans line.
            texts.add(new TextBlock(d.x(), d.y() - d.size() * ASCENT, Math.max(1, width - d.x()), d.size() * LINE,
                    Align.START, Place.TOP, List.of(Item.of(d.text(), d.size(), d.argb(), 1))));
        }
    }

    // The cover where there is one; otherwise the placeholder, which the page draws as the receiver page's note.
    private void cover(float x, float y, float w, float h, float radius, int border, float borderWidth,
                       List<Picture> pictures, List<Box> boxes) {
        pictures.add(new Picture(x, y, w, h, radius, artwork == null));
        if (borderWidth > 0) boxes.add(new Box(x, y, w, h, radius, 0, border, borderWidth));
    }

    private static double averageHue(BufferedImage image) {
        BufferedImage small = smooth(image, 16, 16);
        double x = 0, y = 0, sum = 0;
        for (int j = 0; j < 16; j++) {
            for (int i = 0; i < 16; i++) {
                int argb = small.getRGB(i, j);
                double r = ((argb >> 16) & 255) / 255.0, gr = ((argb >> 8) & 255) / 255.0, b = (argb & 255) / 255.0;
                double max = Math.max(r, Math.max(gr, b)), min = Math.min(r, Math.min(gr, b)), s = max - min;
                if (s < 0.08) continue;
                double h = max == r ? (gr - b) / s : max == gr ? 2 + (b - r) / s : 4 + (r - gr) / s;
                h = Math.toRadians(h * 60);
                x += Math.cos(h) * s;
                y += Math.sin(h) * s;
                sum += s;
            }
        }
        if (sum < 0.5) return 30;
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    private String sceneTime(long position, long duration, boolean stream) {
        return stream ? liveLabel : TrackTime.format(position, duration) + " / " + TrackTime.format(duration, duration);
    }

    private Item second(boolean paused) {
        if (!notice.isEmpty()) return Item.of(notice.replace("\n", "  ·  "), smallSize, 0xAAFFFFFF, 1);
        if (!paused) return Item.of(author, smallSize, 0xAAFFFFFF, 1);
        if (author.isEmpty()) return Item.of(stateLabel, smallSize, 0xAAFFFFFF, 1);
        return new Item(author, "  ·  " + stateLabel, smallSize, 0xAAFFFFFF, 1, 0, 0);
    }

    private int overlayMargin() {
        return Math.round(height * 0.035f);
    }

    private int overlayBarHeight() {
        return Math.max(2, Math.round(height * 0.007f));
    }

    private int overlayBarY() {
        return height - overlayMargin() - overlayBarHeight();
    }

    private int thumbY() {
        return overlayBarY() - Math.round(height * 0.025f) - thumbSize();
    }

    private int overlayTop() {
        return Math.max(0, thumbY() - Math.round(height * 0.06f));
    }

    private int thumbSize() {
        return Math.round(height * 0.1f);
    }

    private int margin() {
        return Math.round(portrait ? width * 0.08f : height * 0.07f);
    }

    private int gap() {
        return Math.round(height * 0.06f);
    }

    private int artX() {
        return portrait ? (width - artWidth) / 2 : margin();
    }

    private int artY() {
        if (portrait) return margin();
        return margin() + Math.round((contentBottom() - margin() - artHeight) / 2f);
    }

    private int textX() {
        if (portrait) return margin();
        return artX() + artWidth + gap();
    }

    private int contentBottom() {
        return barsTop() - Math.round(height * 0.04f);
    }

    private int barsTop() {
        return Math.round(height * (portrait ? 0.74f : 0.55f));
    }

    private int barsBottom() {
        return Math.round(height * (portrait ? 0.87f : 0.82f));
    }

    private int progressY() {
        return Math.round(height * (portrait ? 0.895f : 0.865f));
    }

    private int progressHeight() {
        return Math.max(2, Math.round(height * 0.012f));
    }

    static BufferedImage cover(BufferedImage image, double aspect) {
        int w = image.getWidth(), h = image.getHeight();
        if (w / (double) h > aspect) {
            int cw = Math.max(1, (int) Math.round(h * aspect));
            return image.getSubimage((w - cw) / 2, 0, cw, h);
        }
        int ch = Math.max(1, (int) Math.round(w / aspect));
        return image.getSubimage(0, (h - ch) / 2, w, ch);
    }

    static BufferedImage smooth(BufferedImage image, int w, int h) {
        BufferedImage current = image;
        while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h) {
            current = scaled(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return scaled(current, w, h);
    }

    private static BufferedImage scaled(BufferedImage image, int w, int h) {
        BufferedImage out = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, out.getWidth(), out.getHeight(), null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static BufferedImage blurred(BufferedImage content, double aspect) {
        int w = 64, h = Math.max(8, (int) Math.round(64 / aspect));
        BufferedImage small = smooth(cover(content, aspect), w, h);
        int[] pixels = small.getRGB(0, 0, w, h, null, 0, w);
        for (int pass = 0; pass < 3; pass++) {
            pixels = boxBlur(pixels, w, h, 3, true);
            pixels = boxBlur(pixels, w, h, 3, false);
        }
        small.setRGB(0, 0, w, h, pixels, 0, w);
        return small;
    }

    private static int[] boxBlur(int[] in, int w, int h, int r, boolean rows) {
        int[] out = new int[in.length];
        int lines = rows ? h : w, length = rows ? w : h;
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < length; i++) {
                int a = 0, red = 0, green = 0, blue = 0;
                for (int k = -r; k <= r; k++) {
                    int j = Math.max(0, Math.min(length - 1, i + k));
                    int p = rows ? in[line * w + j] : in[j * w + line];
                    a += p >>> 24;
                    red += (p >> 16) & 0xFF;
                    green += (p >> 8) & 0xFF;
                    blue += p & 0xFF;
                }
                int n = 2 * r + 1;
                int argb = (a / n) << 24 | (red / n) << 16 | (green / n) << 8 | (blue / n);
                if (rows) out[line * w + i] = argb;
                else out[i * w + line] = argb;
            }
        }
        return out;
    }

    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    private static Color average(BufferedImage image) {
        long r = 0, g = 0, b = 0, n = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                if ((argb >>> 24) == 0) continue;
                r += (argb >> 16) & 0xFF;
                g += (argb >> 8) & 0xFF;
                b += argb & 0xFF;
                n++;
            }
        }
        if (n == 0) return Color.WHITE;
        return new Color((int) (r / n), (int) (g / n), (int) (b / n));
    }

    private static Color tint(Color average) {
        float[] hsb = Color.RGBtoHSB(average.getRed(), average.getGreen(), average.getBlue(), null);
        Color bright = Color.getHSBColor(hsb[0], Math.min(0.55f, hsb[1]), 0.95f);
        return new Color(bright.getRed(), bright.getGreen(), bright.getBlue(), 150);
    }
}
