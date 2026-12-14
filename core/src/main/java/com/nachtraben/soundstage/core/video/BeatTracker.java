package com.nachtraben.soundstage.core.video;

import java.util.Arrays;

public final class BeatTracker {

    private static final double MIN_GAP = 0.14;

    private final double[] gaps = new double[10];
    private int count;
    private int next;
    private double slow = 1e-12;
    private double glow;
    private double lastBass;
    private double onsetAt = Double.NEGATIVE_INFINITY;
    private double onset;
    private double beat;
    private double beatAt;
    private double bass;

    public void update(double bass, double dt, double now) {
        slow += (bass - slow) * (1 - Math.exp(-dt / 1.6));
        double relative = bass / Math.max(slow, 1e-12);
        this.bass = Math.min(1, relative / 2.2);
        double target = Math.min(1, Math.max(0, (relative - 0.7) / 1.3));
        glow += (target - glow) * (1 - Math.exp(-dt / (target > glow ? 0.08 : 0.45)));
        onset = 0;
        if (relative > 1.45 && now - onsetAt > MIN_GAP && bass > lastBass * 1.08) {
            onset = Math.min(1, (relative - 1) / 1.5);
            double gap = now - onsetAt;
            onsetAt = now;
            if (gap > 0.28 && gap < 2.2) {
                gaps[next] = gap > 1.05 ? gap / 2 : gap;
                next = (next + 1) % gaps.length;
                count = Math.min(count + 1, gaps.length);
            }
            if (count >= 4) {
                double[] sorted = Arrays.copyOf(gaps, count);
                Arrays.sort(sorted);
                double median = sorted[count / 2];
                int near = 0;
                for (double v : sorted) if (Math.abs(v - median) < median * 0.12) near++;
                beat = near >= Math.ceil(count * 0.6) ? median : 0;
            }
            beatAt = now;
        }
        lastBass = bass;
    }

    // A step with nothing heard: the glow falls back as after a hit, and no bass, hit or beat is reported. The track's
    // own loudness is kept for when the sound returns.
    public void rest(double dt) {
        glow *= Math.exp(-Math.max(0, dt) / 0.45);
        onset = 0;
        bass = 0;
        beat = 0;
        lastBass = 0;
    }

    public double bass() {
        return bass;
    }

    public double glow() {
        return glow;
    }

    public double onset() {
        return onset;
    }

    public double beat() {
        return beat;
    }

    public double beatAt() {
        return beatAt;
    }
}
