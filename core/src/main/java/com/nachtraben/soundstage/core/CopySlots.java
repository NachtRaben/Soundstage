package com.nachtraben.soundstage.core;

import java.util.Arrays;

// The travels a displaced suspension is drawn at this frame, one copy each up to a cap, past which a travel shares the
// nearest one's copy; the buffer grows at once and shrinks after a long quiet spell, so a busy frame is not kept.
public final class CopySlots {
    public static final int SHRINK_RATIO = 4;
    public static final int SHRINK_FRAMES = 300;
    public static final int MAX_COPIES = 32;

    private float[] travels = new float[4];
    private int used;
    private int capacity;
    private int quietPeak;
    private int quietFrames;

    public int slotFor(float travel) {
        for (int i = 0; i < used; i++) {
            if (Float.floatToIntBits(travels[i]) == Float.floatToIntBits(travel)) return i;
        }
        if (used == MAX_COPIES) return nearest(travel);
        if (used == travels.length) travels = Arrays.copyOf(travels, used * 2);
        travels[used] = travel;
        int slot = used++;
        if (capacity < used) capacity = powerOfTwo(used);
        return slot;
    }

    public void endFrame() {
        if (capacity > 1 && used * SHRINK_RATIO <= capacity) {
            quietPeak = Math.max(quietPeak, used);
            if (++quietFrames >= SHRINK_FRAMES) {
                capacity = powerOfTwo(Math.max(1, quietPeak));
                quietFrames = 0;
                quietPeak = 0;
            }
        } else {
            quietFrames = 0;
            quietPeak = 0;
        }
        used = 0;
    }

    public int capacity() {
        return capacity;
    }

    public int used() {
        return used;
    }

    // Read only: the first used() entries are this frame's travels.
    public float[] travels() {
        return travels;
    }

    private int nearest(float travel) {
        int best = 0;
        for (int i = 1; i < used; i++) {
            if (Math.abs(travels[i] - travel) < Math.abs(travels[best] - travel)) best = i;
        }
        return best;
    }

    private static int powerOfTwo(int count) {
        return count <= 1 ? 1 : Integer.highestOneBit(count - 1) << 1;
    }
}
