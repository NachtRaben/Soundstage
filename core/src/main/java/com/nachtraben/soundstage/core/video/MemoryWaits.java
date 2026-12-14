package com.nachtraben.soundstage.core.video;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

// Receivers refused video memory, oldest first. Room given back is offered to them in that order before anything else
// reserves it, so which display shows its picture never depends on whose keyframe arrives first. One thread.
public final class MemoryWaits<K> {

    private final Set<K> waiting = new LinkedHashSet<>();

    // A receiver already waiting keeps its place.
    public void add(K receiver) {
        waiting.add(receiver);
    }

    public void remove(K receiver) {
        waiting.remove(receiver);
    }

    public boolean waits(K receiver) {
        return waiting.contains(receiver);
    }

    // Each waiter in turn is offered the room: one that takes it leaves the line, one that can't keeps its place and
    // the next is asked, so a smaller picture behind a larger one is not held back by it.
    public void offer(Predicate<? super K> takes) {
        Iterator<K> it = waiting.iterator();
        while (it.hasNext()) {
            if (takes.test(it.next())) it.remove();
        }
    }

    public void clear() {
        waiting.clear();
    }
}
