package com.nachtraben.soundstage.core;

import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReferenceArray;

// The last retainedFrames frames of a trace, by sequence, in a ring: a drawn frame's reads neither allocate nor box.
public final class TraceBuffer {

    private static final long NONE = Long.MIN_VALUE;

    private record Slot(long sequence, float[] trace) {}

    private final AtomicReferenceArray<Slot> slots;
    private final int retainedFrames;
    private volatile long newest = NONE;
    private volatile long lowest = NONE;
    private volatile boolean reportedRenumber;

    public TraceBuffer(int retainedFrames) {
        this.retainedFrames = Math.max(1, retainedFrames);
        this.slots = new AtomicReferenceArray<>(this.retainedFrames);
    }

    // Held frames are the retainedFrames up to the newest; one older than those starts the trace again.
    public void record(long sequence, float[] trace) {
        long top = newest;
        if (top != NONE && sequence < top - retainedFrames) {
            if (!reportedRenumber) {
                reportedRenumber = true;
                LoggerFactory.getLogger("Soundstage").debug("A speaker's trace started again at frame {}: it was "
                        + "at {}, holding {} frames.", sequence, top, size());
            }
            clear();
            top = NONE;
        } else {
            reportedRenumber = false;
        }
        // Just past the held window: it would take the newest frame's slot.
        if (top != NONE && sequence == top - retainedFrames) return;
        slots.set(slot(sequence), new Slot(sequence, trace));
        if (top == NONE || sequence > top) {
            top = sequence;
            newest = top;
        }
        long low = lowest == NONE ? sequence : Math.min(lowest, sequence);
        long floor = top - retainedFrames + 1;
        if (low < floor) {
            low = floor;
            while (low < top && frame(low) == null) low++;
        }
        lowest = low;
    }

    private int slot(long sequence) {
        return (int) Math.floorMod(sequence, (long) retainedFrames);
    }

    public int size() {
        long top = newest;
        if (top == NONE) return 0;
        int count = 0;
        for (long s = top - retainedFrames + 1; s <= top; s++) {
            if (frame(s) != null) count++;
        }
        return count;
    }

    public long lowestSequence() {
        long low = lowest;
        return low == NONE ? -1 : low;
    }

    public long highestSequence() {
        long top = newest;
        return top == NONE ? -1 : top;
    }

    public void clear() {
        for (int i = 0; i < slots.length(); i++) slots.set(i, null);
        newest = NONE;
        lowest = NONE;
    }

    public boolean isEmpty() {
        return newest == NONE;
    }

    // One frame's samples as recorded, or null; callers only read them.
    public float[] frame(long sequence) {
        long top = newest;
        if (top == NONE || sequence > top || sequence <= top - retainedFrames) return null;
        Slot held = slots.get(slot(sequence));
        return held != null && held.sequence == sequence ? held.trace : null;
    }

    public float sample(double sequence) {
        if (sequence < 0) {
            return 0.0f;
        }

        long frame = (long) Math.floor(sequence);
        double withinFrame = (sequence - frame) * ConeExcursionModel.TRACE_SAMPLES_PER_FRAME;
        int index = (int) Math.floor(withinFrame);
        float blend = (float) (withinFrame - index);

        float current = at(frame, index);
        float next = index + 1 < ConeExcursionModel.TRACE_SAMPLES_PER_FRAME
                ? at(frame, index + 1)
                : at(frame + 1, 0);

        return current * (1.0f - blend) + next * blend;
    }

    public float peak(double sequence, int framesBack) {
        if (sequence < 0) {
            return 0.0f;
        }

        long end = (long) Math.floor(sequence);
        long start = Math.max(0L, end - framesBack);
        float peak = 0.0f;
        for (long frame = start; frame <= end; frame++) {
            float[] trace = frame(frame);
            if (trace == null) {
                continue;
            }
            for (float value : trace) {
                if (value > peak) {
                    peak = value;
                }
            }
        }
        return peak;
    }

    private float at(long frame, int index) {
        float[] trace = frame(frame);
        if (trace == null || index < 0 || index >= trace.length) {
            return 0.0f;
        }
        return trace[index];
    }
}
