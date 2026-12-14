package com.nachtraben.soundstage.core;

public final class ArrivalLateness {

    public static final long BASELINE_WINDOW_NANOS = 10_000_000_000L;

    public static final long PEAK_WINDOW_NANOS = 300_000_000_000L;

    public static final long MARGIN_NANOS = 300_000_000L;

    public static final int MAX_LEAD_FRAMES = 75;

    private final Window baseline = new Window();
    private final Window peaks = new Window();

    public void observe(long sequence, long nanos) {
        long offset = nanos - sequence * AudibleClock.FRAME_NANOS;
        while (!baseline.isEmpty() && nanos - baseline.firstNanos() > BASELINE_WINDOW_NANOS) {
            baseline.pollFirst();
        }
        while (!baseline.isEmpty() && baseline.lastValue() >= offset) {
            baseline.pollLast();
        }
        baseline.addLast(nanos, offset);
        long lateness = offset - baseline.firstValue();

        evictPeaks(nanos);
        while (!peaks.isEmpty() && peaks.lastValue() <= lateness) {
            peaks.pollLast();
        }
        peaks.addLast(nanos, lateness);
    }

    public void rebase() {
        baseline.clear();
    }

    public void reset() {
        baseline.clear();
        peaks.clear();
    }

    public long peakLatenessNanos(long nanos) {
        evictPeaks(nanos);
        return peaks.isEmpty() ? 0L : peaks.firstValue();
    }

    public int leadFrames(long nanos, int minimumFrames) {
        long needed = peakLatenessNanos(nanos) + MARGIN_NANOS;
        long frames = (needed + AudibleClock.FRAME_NANOS - 1) / AudibleClock.FRAME_NANOS;
        return (int) Math.max(minimumFrames, Math.min(MAX_LEAD_FRAMES, frames));
    }

    private void evictPeaks(long nanos) {
        while (!peaks.isEmpty() && nanos - peaks.firstNanos() > PEAK_WINDOW_NANOS) {
            peaks.pollFirst();
        }
    }

    // A queue of times and values in two growing rings, so a packet observed makes nothing once they have grown.
    private static final class Window {
        private long[] nanos = new long[64];
        private long[] values = new long[64];
        private int head;
        private int size;

        boolean isEmpty() {
            return size == 0;
        }

        long firstNanos() {
            return nanos[head];
        }

        long firstValue() {
            return values[head];
        }

        long lastValue() {
            return values[(head + size - 1) & (values.length - 1)];
        }

        void pollFirst() {
            head = (head + 1) & (nanos.length - 1);
            size--;
        }

        void pollLast() {
            size--;
        }

        void addLast(long at, long value) {
            if (size == nanos.length) grow();
            int slot = (head + size) & (nanos.length - 1);
            nanos[slot] = at;
            values[slot] = value;
            size++;
        }

        void clear() {
            head = 0;
            size = 0;
        }

        private void grow() {
            long[] grownNanos = new long[nanos.length * 2];
            long[] grownValues = new long[values.length * 2];
            for (int i = 0; i < size; i++) {
                int slot = (head + i) & (nanos.length - 1);
                grownNanos[i] = nanos[slot];
                grownValues[i] = values[slot];
            }
            nanos = grownNanos;
            values = grownValues;
            head = 0;
        }
    }
}
