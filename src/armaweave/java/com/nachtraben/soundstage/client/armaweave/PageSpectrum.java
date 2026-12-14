package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.core.HeardSamples;
import com.nachtraben.soundstage.core.SpectrumAnalyser;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.Canvas;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

// The bars beside the transport keys: what this player hears from the receiver, from the same window centred on the
// heard position that the display's card reads. The analysis runs off the render thread, at most 30 times a second.
final class PageSpectrum implements Shown.Paint {
    private static final int COLOUR = 0xFF46B3FF;
    private static final int BARS = 28;
    private static final long STEP_NANOS = 1_000_000_000L / 30;
    private static final long PAUSED_AFTER_NANOS = 500_000_000L;
    private static final ExecutorService ANALYSIS = Executors.newSingleThreadExecutor(r -> {
        Thread thread = DaemonThreads.create("Soundstage-Page-Spectrum", r);
        return thread;
    });

    private final PagePos pos;
    private final SpectrumAnalyser analyser = new SpectrumAnalyser(48_000, BARS);
    private static final double RISE_SECONDS = 0.05;
    private static final double FALL_SECONDS = 0.25;
    // Written only while busy is unset, and read only by the analysis it then starts.
    private final float[] left = new float[SpectrumAnalyser.FFT_SIZE];
    private final float[] right = new float[SpectrumAnalyser.FFT_SIZE];
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile double[] bars = new double[BARS];
    private final double[] shown = new double[BARS];
    private long lastStep, lastPaint;

    private final PageWorld game;

    PageSpectrum(PageWorld game, PagePos pos) {
        this.game = game;
        this.pos = pos;
    }

    @Override
    public void paint(Canvas c, Map<String, Object> values, float x, float y, float w, float h) {
        long now = System.nanoTime();
        if (now - lastStep >= STEP_NANOS) {
            lastStep = now;
            step(now);
        }
        double dt = lastPaint == 0 ? 0 : Math.min(0.1, (now - lastPaint) / 1e9);
        lastPaint = now;
        double[] target = bars;
        float gap = 1, bar = Math.max(1, (w - gap * (BARS - 1)) / BARS);
        double rise = 1 - Math.exp(-dt / RISE_SECONDS), fall = 1 - Math.exp(-dt / FALL_SECONDS);
        for (int i = 0; i < BARS; i++) {
            shown[i] += (target[i] - shown[i]) * (target[i] > shown[i] ? rise : fall);
            float bh = (float) (shown[i] * h);
            if (bh < 0.5f) continue;
            c.fillRoundRect(x + i * (bar + gap), y + h - bh, bar, bh, Math.min(1, bar / 2),
                    (COLOUR & 0x00FFFFFF) | 0xB0000000);
        }
    }

    private void step(long now) {
        ClientAudioReceiver audio = game.audio(pos);
        if (audio == null || audio.syncNanos() - audio.lastPacketNanos > PAUSED_AFTER_NANOS) {
            bars = new double[BARS];
            return;
        }
        double audible = audio.audibleSequenceThisFrame();
        if (audible < 0 || !busy.compareAndSet(false, true)) return;
        long end = HeardSamples.centredEnd(audible, left.length);
        if (!HeardSamples.stereo(left, right, end, audio.ring::get)) {
            busy.set(false);
            return;
        }
        ANALYSIS.execute(() -> {
            try {
                bars = analyser.update(left, right, STEP_NANOS / 1e9).clone();
            } finally {
                busy.set(false);
            }
        });
    }
}
