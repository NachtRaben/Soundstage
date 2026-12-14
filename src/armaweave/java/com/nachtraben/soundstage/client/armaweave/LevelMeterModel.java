package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.audio.LevelsHere;
import com.nachtraben.soundstage.core.acoustics.MeterScale;
import com.nachtraben.soundstage.core.acoustics.MeterScale.Marks;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import dev.armadeus.armaweave.bind.Live;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

// The HUD level meter's page model. Bars and numbers are live, read from the latest levels every frame; the marks
// (silent line, peak) and whether anything is heard are plain values, so the page is told only when one moves.
public record LevelMeterModel(boolean heard, Live<String> total, List<Row> rows) {
    private static final String[] REGION = {"deep", "bass", "mids", "treble"};

    public record Row(String cls, String name, Live<Double> level, Live<Double> quiet, Live<String> number,
            double floor,
                      double peak, boolean showPeak) {
    }

    // The newest decibels of a region (fast for the bar, slow for the number), through the levels supplier.
    private interface Pick {
        double at(LevelsHere here, int region);
    }

    public static LevelMeterModel of(Supplier<LevelsHere> levels, Function<String, String> text, boolean heard,
            Marks[] marks) {
        List<Row> rows = new ArrayList<>();
        for (int b = 0; b < Bands.COUNT; b++) {
            int region = b;
            rows.add(new Row("r" + b, text.apply("gui.soundstage.meter." + REGION[b]),
                    () -> MeterScale.percent(read(levels, region, (h, r) -> h.fastDb()[r])),
                    () -> MeterScale.quietPercent(read(levels, region, (h, r) -> h.fastDb()[r]), read(levels, region,
                            (h, r) -> h.floorDb()[r])),
                    whole(() -> read(levels, region, (h, r) -> h.liveDb()[r]), ""),
                    marks[b].floor(), marks[b].peak(), marks[b].showPeak()));
        }
        String unit = " " + text.apply("gui.soundstage.meter.unit");
        Live<String> total = whole(() -> {
            LevelsHere here = levels.get();
            return here == null ? Double.NEGATIVE_INFINITY : here.liveTotalDb();
        }, unit);
        return new LevelMeterModel(heard, total, rows);
    }

    private static double read(Supplier<LevelsHere> levels, int region, Pick pick) {
        LevelsHere here = levels.get();
        return here == null ? Double.NEGATIVE_INFINITY : pick.at(here, region);
    }

    // A number as whole decibels that builds its text again only when the decibels change.
    private static Live<String> whole(Supplier<Double> db, String unit) {
        return new Live<>() {
            private long shown = Long.MIN_VALUE;
            private String text = MeterScale.number(Double.NEGATIVE_INFINITY);

            @Override
            public String get() {
                double now = db.get();
                long rounded = Double.isNaN(now) || now < 0.0 ? Long.MIN_VALUE : Math.round(now);
                if (rounded != shown) {
                    shown = rounded;
                    text = rounded == Long.MIN_VALUE ? MeterScale.number(now) : rounded + unit;
                }
                return text;
            }
        };
    }
}
