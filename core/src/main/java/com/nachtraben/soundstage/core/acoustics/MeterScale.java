package com.nachtraben.soundstage.core.acoustics;

// The level meter's axis and what a bar is drawn from: decibels to shares of the bar, and the marks that move slowly.
public final class MeterScale {
    public static final double MIN_DB = 30.0;
    public static final double MAX_DB = 140.0;
    // A peak mark shows only this far (in percent of the bar) past the bar's own end.
    private static final double PEAK_GAP = 2.0;

    // Where a region's marks stand, in percent of the bar: where it falls silent and its held peak.
    public record Marks(double floor, double peak, boolean showPeak) {
        public static Marks of(double floorDb, double peakDb, double levelDb) {
            double level = percent(levelDb);
            double peak = percent(peakDb);
            return new Marks(percent(floorDb), peak, peak > level + PEAK_GAP);
        }

        // Whether the page must be told: a mark moved by more than a pixel or two, or the peak mark came or went.
        public boolean differs(Marks other) {
            return other == null || showPeak != other.showPeak || Math.abs(floor - other.floor) >= 1.0
                    || (showPeak && Math.abs(peak - other.peak) >= PEAK_GAP);
        }
    }

    private MeterScale() {
    }

    // Percent of the bar for a level; nothing heard (negative infinity or NaN) is an empty bar.
    public static double percent(double db) {
        if (Double.isNaN(db)) return 0.0;
        return Math.max(0.0, Math.min(100.0, 100.0 * (db - MIN_DB) / (MAX_DB - MIN_DB)));
    }

    // The part of the bar under the region's silent mark, drawn dim: the bar up to the mark, never past the level.
    public static double quietPercent(double levelDb, double floorDb) {
        return Math.min(percent(levelDb), percent(floorDb));
    }

    // Whole decibels, or a dash for what nothing reaches.
    public static String number(double db) {
        if (Double.isNaN(db) || db < 0.0) return "–";
        return Long.toString(Math.round(db));
    }
}
