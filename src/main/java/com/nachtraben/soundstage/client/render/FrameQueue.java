package com.nachtraben.soundstage.client.render;

import java.util.ArrayList;

// One frame's queued draws up to a bound: past it the newest are left out, so what was queued first keeps its draw.
public final class FrameQueue<T> extends ArrayList<T> {
    private final int bound;

    FrameQueue(int bound) {
        this.bound = bound;
    }

    // Checked before making an entry, so a full frame makes nothing it would drop.
    public boolean full() {
        return size() >= bound;
    }

    @Override
    public boolean add(T item) {
        return !full() && super.add(item);
    }
}
