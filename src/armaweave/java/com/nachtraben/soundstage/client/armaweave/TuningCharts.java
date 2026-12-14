package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.acoustics.SetupWalk.Series;
import com.nachtraben.soundstage.core.acoustics.Setups;
import com.nachtraben.soundstage.core.acoustics.SetupWalk.Walk;
import com.nachtraben.soundstage.core.acoustics.model.Bands;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// The tuning page's two charts as plain numbers the page draws: the level against distance for one setup, and every
// setup's reach as a bar. Positions are pixels in the chart's own box, or percent for the bars.
final class TuningCharts {
    static final double W = 262;
    static final double H = 150;
    private static final double MARGIN_MIN = -20.0;
    private static final double MARGIN_MAX = 60.0;
    private static final double[] VANILLA = {16, 48, 64};
    private static final double[] AXIS = {100, 200, 400, 800};
    private static final String[] REGION = {"gui.soundstage.meter.deep", "gui.soundstage.meter.bass",
            "gui.soundstage.meter.mids", "gui.soundstage.meter.treble"};

    // A setup walked out in front: this model's levels, the comparison model's (null when there is none), and where
    // each region falls silent.
    record Curves(String setup, Series main, Series compare, Walk walk, Walk compareWalk, String compareName) {
    }

    record Line(String cls, List<Double> values) {
        static Line of(String cls, double[] values) {
            return new Line(cls, Arrays.stream(values).boxed().toList());
        }
    }

    record Mark(double pos, String label) {
    }

    record Floor(String cls, double y) {
    }

    record Silent(String cls, String region, String blocks) {
    }

    // One model's numbers for the chosen setup: where each region falls silent, how far it carries, how far it is sent.
    record Stat(String label, String deep, String bass, String mids, String treble, String reach, String sent) {
    }

    record Chart(double w, double h, double min, double max, List<Line> faint, List<Line> lines, List<Floor> floors,
                 List<Mark> yTicks, List<Mark> xTicks, String extent, List<Silent> silent, String compareName,
                 boolean compared, double zeroY, List<Stat> stats) {
        Chart {
            faint = List.copyOf(faint);
            lines = List.copyOf(lines);
            floors = List.copyOf(floors);
            yTicks = List.copyOf(yTicks);
            xTicks = List.copyOf(xTicks);
            silent = List.copyOf(silent);
            stats = List.copyOf(stats);
        }
    }

    record Tick(String cls, double pos, String title) {
    }

    record BarRow(String id, String name, String about, String reach, double reachPos, List<Tick> ticks,
                  double comparePos, String compare, String silent) {
        BarRow {
            ticks = List.copyOf(ticks);
        }
    }

    record Bars(List<BarRow> rows, List<Mark> guides, List<Mark> axis, boolean compared) {
        Bars {
            rows = List.copyOf(rows);
            guides = List.copyOf(guides);
            axis = List.copyOf(axis);
        }
    }

    private TuningCharts() {
    }

    static Chart chart(Curves c, TuningText words) {
        Series s = c.main();
        double min = MARGIN_MIN;
        double max = MARGIN_MAX;
        List<Line> faint = new ArrayList<>();
        List<Line> lines = new ArrayList<>();
        List<Silent> silent = new ArrayList<>();
        for (int b = 0; b < Bands.COUNT; b++) {
            if (c.compare() != null) faint.add(Line.of("curve faint r" + b, margin(c.compare(), b)));
            lines.add(Line.of("curve r" + b, margin(s, b)));
            silent.add(new Silent("r" + b, words.text(REGION[b]), blocks(words, c.walk().silentAt()[b])));
        }
        List<Floor> zero = List.of(new Floor("zero", y(0.0, min, max)));
        List<Mark> yTicks = new ArrayList<>();
        for (double v = min; v <= max; v += 20.0) yTicks.add(new Mark(y(v, min, max),
                String.format(Locale.ROOT, "%+.0f", v).replace("+0", "0")));
        List<Mark> xTicks = new ArrayList<>();
        for (double d : VANILLA) {
            if (d < s.to()) xTicks.add(new Mark(x(d, s.to()), String.format(Locale.ROOT, "%.0f", d)));
        }
        List<Stat> stats = new ArrayList<>();
        stats.add(stat(words.text("gui.soundstage.tuning.chart.now"), c.walk(), words));
        if (c.compareWalk() != null) stats.add(stat(c.compareName(), c.compareWalk(), words));
        return new Chart(W, H, min, max, faint, lines, zero, yTicks, xTicks,
                String.format(Locale.ROOT, "%.0f", s.to()), silent, c.compareName(), c.compare() != null,
                zero.get(0).y(), stats);
    }

    private static Stat stat(String label, Walk w, TuningText words) {
        double[] at = w.silentAt();
        return new Stat(label, blocks(words, at[0]), blocks(words, at[1]), blocks(words, at[2]), blocks(words, at[3]),
                blocks(words, w.reach()), blocks(words, w.sent()));
    }

    // A region's level over its own hearing floor, so every line crosses zero where that region falls silent.
    private static double[] margin(Series s, int band) {
        double[] row = s.levelDb()[band].clone();
        for (int i = 0; i < row.length; i++) row[i] -= s.floorDb()[band];
        return row;
    }

    private static double y(double db, double min, double max) {
        return H * (1.0 - (Math.max(min, Math.min(max, db)) - min) / (max - min));
    }

    // The curves start at one block, so that is the chart's left edge.
    private static double x(double blocks, double to) {
        return (blocks - 1.0) / (to - 1.0) * W;
    }

    static Bars bars(List<Walk> main, List<Walk> compare, TuningText words) {
        double top = 100.0;
        for (Walk w : main) top = Math.max(top, widest(w));
        if (compare != null) {
            for (Walk w : compare) top = Math.max(top, widest(w));
        }
        top = Math.min(1000.0, Math.ceil(top / 50.0) * 50.0);
        List<BarRow> rows = new ArrayList<>();
        for (int i = 0; i < main.size(); i++) {
            Walk w = main.get(i);
            List<Tick> ticks = new ArrayList<>();
            StringBuilder silent = new StringBuilder();
            for (int b = 0; b < Bands.COUNT; b++) {
                double at = w.silentAt()[b];
                String region = words.text(REGION[b]);
                if (at > 0.0) ticks.add(new Tick("r" + b, pos(at, top), region + ": " + blocks(words, at)));
                silent.append(b == 0 ? "" : " · ").append(blocks(words, at));
            }
            Walk other = compare == null || i >= compare.size() ? null : compare.get(i);
            rows.add(new BarRow(w.setup(), words.setup(w.setup()), Setups.named(w.setup()).about(),
                    blocks(words, w.reach()), pos(w.reach(), top),
                    ticks, other == null ? -1.0 : pos(other.reach(), top),
                    other == null ? "" : blocks(words, other.reach()),
                    silent.toString()));
        }
        List<Mark> guides = new ArrayList<>();
        for (double d : VANILLA) guides.add(new Mark(pos(d, top), String.format(Locale.ROOT, "%.0f", d)));
        List<Mark> axis = new ArrayList<>();
        for (double d : AXIS) {
            if (d <= top) axis.add(new Mark(pos(d, top), String.format(Locale.ROOT, "%.0f", d)));
        }
        return new Bars(rows, guides, axis, compare != null);
    }

    // The farthest a setup's bar or ticks go, never counting a region that is always heard.
    private static double widest(Walk w) {
        double far = Double.isInfinite(w.reach()) ? 0.0 : w.reach();
        for (double s : w.silentAt()) {
            if (!Double.isInfinite(s)) far = Math.max(far, s);
        }
        return far;
    }

    // Square-root scale, so a mini's 16 blocks and a festival's 500 both show.
    private static double pos(double blocks, double top) {
        if (Double.isInfinite(blocks)) return 100.0;
        return Math.sqrt(Math.max(0.0, Math.min(blocks, top)) / top) * 100.0;
    }

    static String blocks(TuningText words, double v) {
        if (v == 0.0) return "–";
        if (Double.isInfinite(v)) return words.text("gui.soundstage.tuning.never");
        return String.format(Locale.ROOT, "%.0f", v);
    }
}
