package com.nachtraben.soundstage.core.video;

import java.util.function.BooleanSupplier;

public final class SurroundBuffer {

    public static final int CHANNELS = 6;
    public static final int SAMPLE_RATE = 48_000;
    public static final int CAPACITY_SAMPLES = SAMPLE_RATE * 8;

    private volatile BooleanSupplier wanted = () -> false;
    private short[] ring;
    private int generation;
    private long firstSample;
    private long endSample;
    private boolean running;

    public void setWanted(BooleanSupplier wanted) {
        this.wanted = wanted;
    }

    public boolean wanted() {
        return wanted.getAsBoolean();
    }

    public synchronized int begin(long startMillis) {
        generation++;
        firstSample = startMillis * (SAMPLE_RATE / 1000);
        endSample = firstSample;
        running = true;
        return generation;
    }

    public synchronized long heldBytes() {
        return ring == null ? 0 : (long) ring.length * Short.BYTES;
    }

    // A receiver not playing surround holds nothing: the ring is made again when surround is next written.
    public synchronized void clear() {
        generation++;
        running = false;
        endSample = firstSample;
        ring = null;
    }

    public synchronized void write(int generation, long at, short[] interleaved, int samples) {
        if (!running || generation != this.generation || samples <= 0) return;
        if (ring == null) ring = new short[CAPACITY_SAMPLES * CHANNELS];
        if (at != endSample) {
            firstSample = at;
            endSample = at;
        }
        // Only the newest CAPACITY_SAMPLES of a longer write stay; the older ones would be overwritten in it.
        int kept = Math.min(samples, CAPACITY_SAMPLES);
        copy(interleaved, samples - kept, ring, endSample + samples - kept, kept, true);
        endSample += samples;
        firstSample = Math.max(firstSample, endSample - CAPACITY_SAMPLES);
    }

    public synchronized boolean read(long at, int samples, short[] out) {
        if (!running || ring == null || at < firstSample || at + samples > endSample) return false;
        if (samples > 0) copy(out, 0, ring, at, samples, false);
        return true;
    }

    // At most two runs, split where the ring wraps; into the ring when writing, out of it otherwise.
    private static void copy(short[] flat, int flatSample, short[] ring, long ringSample, int samples,
                             boolean writing) {
        int slot = (int) Math.floorMod(ringSample, (long) CAPACITY_SAMPLES);
        int first = Math.min(samples, CAPACITY_SAMPLES - slot);
        int rest = samples - first;
        if (writing) {
            System.arraycopy(flat, flatSample * CHANNELS, ring, slot * CHANNELS, first * CHANNELS);
            if (rest > 0) System.arraycopy(flat, (flatSample + first) * CHANNELS, ring, 0, rest * CHANNELS);
        } else {
            System.arraycopy(ring, slot * CHANNELS, flat, flatSample * CHANNELS, first * CHANNELS);
            if (rest > 0) System.arraycopy(ring, 0, flat, (flatSample + first) * CHANNELS, rest * CHANNELS);
        }
    }
}
