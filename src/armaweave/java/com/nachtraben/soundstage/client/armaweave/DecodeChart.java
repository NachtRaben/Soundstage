package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.video.DecodeMetrics;
import dev.armadeus.armaweave.Canvas;
import dev.armadeus.armaweave.media.widgets.MediaPanel;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

// Two minutes of pictures, a bar a second, read twice a second. This computer: the share put on the screen in its
// decoder's colour, the share missed above it in red.
final class DecodeChart implements Shown.Paint {
    private static final long READ_NANOS = 500_000_000L;
    private static final int MISSED = 0xE0D9534F;

    record Bars(float[] filled, int[] colour, boolean[] missedAbove) {
        static final Bars NONE = new Bars(new float[0], new int[0], new boolean[0]);
    }

    private final Supplier<Bars> source;
    private Bars bars;
    private long readAt;

    DecodeChart(Supplier<Bars> source) {
        this.source = source;
    }

    static Bars computer(DecodeMetrics.Snapshot m, List<MediaPanel.Line> providers) {
        int[] on = m.shownPerSecond();
        int[] missed = m.missedPerSecond();
        int[] who = m.providerPerSecond();
        String[] names = m.providers();
        Bars bars = empty(on.length);
        for (int i = 0; i < on.length; i++) {
            int all = on[i] + missed[i];
            if (all == 0) continue;
            String name = who[i] >= 0 && who[i] < names.length ? names[who[i]] : null;
            bars.filled()[i] = (float) on[i] / all;
            bars.colour()[i] = 0xE0000000 | ComputerDecoders.rgb(providers, name);
            bars.missedAbove()[i] = missed[i] > 0;
        }
        return bars;
    }

    private static Bars empty(int seconds) {
        float[] filled = new float[seconds];
        Arrays.fill(filled, Float.NaN);
        return new Bars(filled, new int[seconds], new boolean[seconds]);
    }

    @Override
    public void paint(Canvas c, Map<String, Object> values, float x, float y, float w, float h) {
        long now = System.nanoTime();
        if (bars == null || now - readAt > READ_NANOS) {
            bars = source.get();
            readAt = now;
        }
        int seconds = bars.filled().length;
        if (seconds == 0) return;
        float bar = w / seconds;
        for (int i = 0; i < seconds; i++) {
            float filled = bars.filled()[i];
            if (Float.isNaN(filled)) continue;
            float onHeight = h * filled;
            float bx = x + i * bar;
            float bw = Math.max(1, bar - 1);
            if (onHeight > 0) c.fillRect(bx, y + h - onHeight, bw, onHeight, bars.colour()[i]);
            if (bars.missedAbove()[i]) c.fillRect(bx, y, bw, h - onHeight, MISSED);
        }
    }
}
