package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.TrackTime;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.StationPalette;

import java.awt.image.BufferedImage;
import java.util.Map;

// A featured station's own look, laid out in the station app's TV units: 960 by 540, scaled to the card. A page draws
// the look; this keeps its colours and the spectrum the card's compose pass draws under it.
public final class StationCard {
    public static final int BARS = 32;

    public static final float ROW_TOP = 143;
    public static final float ROW_BOTTOM = 513;
    public static final float COLUMN_X = 48 + 0.45f * 864;
    public static final float COLUMN_W = 912 - COLUMN_X;
    public static final float TEXT_X = COLUMN_X + 24;
    public static final float TEXT_W = COLUMN_W - 48;

    public record Labels(String station, String upNext, String autoDj, String live, String justPlayed, String choon,
                         String poon, String djftw) {}

    // What a page draws: the station's feed, its colours, its labels and the clock as shown now.
    public record Shown(StationNowPlaying np, StationPalette.Tokens tokens, Labels labels, String time) {}

    // Where the pieces sit in design units: a wide card keeps the app's 960 by 540 TV; a tall one is 540 wide, with the
    // cover over the column of title, spectrum, votes and tiles.
    public record Layout(boolean portrait, float w, float h, float u, float artSide, float artX, float artY, float colX,
                         float colW, float colTop) {
        public float barsTop() {
            return colTop + 97;
        }
    }

    public static Layout layout(int width, int height, StationNowPlaying np) {
        float blockH = 85 + 69 + 107 + (np != null && footer(np) ? 74 : 0);
        if (width >= height) {
            float u = Math.min(width / 960f, height / 540f);
            float side = artSide();
            float paneW = 0.45f * 864 - 32;
            return new Layout(false, 960, 540, u, side, 64 + (paneW - side) / 2, (ROW_TOP + ROW_BOTTOM) / 2 - side / 2,
                    COLUMN_X, COLUMN_W, (ROW_TOP + ROW_BOTTOM) / 2 - blockH / 2);
        }
        float u = width / 540f, h = height / u;
        float side = Math.max(120, Math.min(Math.min(492, 0.45f * h), h - 136 - 4 - blockH - 20));
        return new Layout(true, 540, h, u, side, (540 - side) / 2, 136, 0, 540, 136 + side + 4);
    }

    private final int width;
    private final int height;

    private StationNowPlaying np;
    private Labels labels = new Labels("", "", "", "", "", "", "", "");
    private StationPalette.Tokens tokens = StationPalette.HIVE_NIGHT;

    StationCard(int width, int height) {
        this.width = width;
        this.height = height;
    }

    void set(StationNowPlaying np, BufferedImage cover, Labels labels, boolean matchArt) {
        this.np = np;
        this.labels = labels;
        StationPalette.Tokens derived = null;
        if (matchArt && cover != null && !np.placeholderArt()) {
            BufferedImage sample = NowPlayingCardPainter.smooth(cover, StationPalette.SAMPLE, StationPalette.SAMPLE);
            derived = StationPalette.derive(sample.getRGB(0, 0, StationPalette.SAMPLE, StationPalette.SAMPLE, null,
                    0, StationPalette.SAMPLE));
        }
        tokens = derived != null ? derived : StationPalette.HIVE_NIGHT;
    }

    StationPalette.Tokens tokens() {
        return tokens;
    }

    Shown shown(long position) {
        return new Shown(np, tokens, labels, time(position));
    }

    public static float artSide() {
        return Math.min(ROW_BOTTOM - ROW_TOP - 32, 0.45f * 864 - 32);
    }

    // The footer holds the song just played and the one up next, as tiles under the votes.
    public static boolean footer(StationNowPlaying np) {
        return !np.history().isEmpty() || !np.live() && !np.nextTitle().isEmpty();
    }

    public static float blockTop(StationNowPlaying np) {
        float h = 85 + 69 + 107 + (footer(np) ? 74 : 0);
        return (ROW_TOP + ROW_BOTTOM) / 2 - h / 2;
    }

    public static float barsTop(StationNowPlaying np) {
        return blockTop(np) + 85 + 12;
    }

    // boxes, when not null, are where a page drawing the station's look left room for the spectrum ("bars"), as left,
    // top, right and bottom in card pixels.
    void params(CardParams p, double[] bars, long position, Map<String, int[]> boxes) {
        int[] box = boxes == null ? null : boxes.get("bars");
        p.set(CardParams.MODE, CardParams.MODE_CARD);
        long duration = np == null ? 0 : np.durationMillis();
        int played = duration > 0 ? (int) Math.round(BARS * Math.max(0, Math.min(1, position / (double) duration)))
                : BARS;
        p.set(CardParams.FLAGS, played < BARS ? CardParams.FLAG_SPLIT : 0);
        p.set(CardParams.WIDTH, width);
        p.set(CardParams.HEIGHT, height);
        Layout lay = layout(width, height, np);
        float u = lay.u();
        float ox = (width - lay.w() * u) / 2f, oy = (height - lay.h() * u) / 2f;
        float barsTop = np == null ? 0 : lay.barsTop();
        int left = Math.round(ox + (lay.colX() + 24) * u), right = Math.round(ox + (lay.colX() + lay.colW() - 24) * u);
        int top = Math.round(oy + barsTop * u), bottom = Math.round(oy + (barsTop + 40) * u);
        if (box != null) {
            left = box[0];
            top = box[1];
            right = box[2];
            bottom = box[3];
        } else if (boxes != null) {
            // A page showing no spectrum, or one scrolled out of sight: an empty band, so no bars are drawn.
            left = 0;
            right = 0;
            top = 0;
            bottom = 0;
        }
        p.set(CardParams.BAR_LEFT, left);
        p.set(CardParams.BAR_RIGHT, right);
        p.set(CardParams.BARS_TOP, top);
        p.set(CardParams.BARS_BOTTOM, bottom);
        p.colour(CardParams.BAR_RG, tokens.accent());
        p.colour(CardParams.BAR2_RG, tokens.idle());
        p.set(CardParams.BAR_COUNT, BARS);
        p.set(CardParams.BAR_SPLIT, played);
        p.colour(CardParams.PLAIN_TOP_RG, tokens.background());
        p.colour(CardParams.PLAIN_BOTTOM_RG, tokens.background());
        float max = bottom - top;
        for (int i = 0; i < BARS; i++) {
            double h = bars == null ? 0 : barPeak(bars, i, BARS);
            h = Math.max(0, Math.min(1, h));
            p.set(CardParams.BAR_HEIGHTS + i, Math.round((float) Math.max(3 * u, h * max) * 16));
        }
        p.set(CardParams.PROGRESS_H, 0);
    }

    String time(long position) {
        if (np == null || np.durationMillis() <= 0) return labels.live();
        return TrackTime.format(position, np.durationMillis()) + "|"
                + TrackTime.format(np.durationMillis(), np.durationMillis());
    }

    // Bar `bar` of `count` takes the loudest of its share of the bands, so the bars span the analyser's whole range.
    static double barPeak(double[] bands, int bar, int count) {
        int from = bar * bands.length / count;
        int to = Math.max(from + 1, (bar + 1) * bands.length / count);
        double peak = 0;
        for (int j = from; j < Math.min(bands.length, to); j++) peak = Math.max(peak, bands[j]);
        return peak;
    }
}
