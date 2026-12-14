package com.nachtraben.soundstage.core.link;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

// A listener joins when the test first passes and stays until it has failed for HOLD_TICKS in a row, so an edge doesn't
// churn. Changed on one thread; the set, read anywhere, is rebuilt only when someone joins or leaves.
public final class AudienceHold<P> {
    public static final int HOLD_TICKS = 40;

    private final List<P> held = new ArrayList<>();
    private long[] passedAt = new long[8];
    private volatile Set<P> view = Set.of();
    private boolean changed;

    public Set<P> view() {
        return view;
    }

    public int size() {
        return held.size();
    }

    public void pass(P listener, long tick) {
        int at = indexOf(listener);
        if (at >= 0) {
            passedAt[at] = tick;
            return;
        }
        if (held.size() == passedAt.length) passedAt = Arrays.copyOf(passedAt, passedAt.length * 2);
        passedAt[held.size()] = tick;
        held.add(listener);
        changed = true;
    }

    // Drops whoever has not passed for HOLD_TICKS and whoever is gone, then publishes the set if it changed.
    public void prune(long tick, Predicate<P> gone) {
        for (int i = held.size() - 1; i >= 0; i--) {
            if (tick - passedAt[i] < HOLD_TICKS && !gone.test(held.get(i))) continue;
            int last = held.size() - 1;
            held.set(i, held.get(last));
            passedAt[i] = passedAt[last];
            held.remove(last);
            changed = true;
        }
        if (!changed) return;
        changed = false;
        view = held.isEmpty() ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(held));
    }

    public void clear() {
        held.clear();
        changed = false;
        view = Set.of();
    }

    private int indexOf(P listener) {
        for (int i = 0; i < held.size(); i++) {
            if (held.get(i) == listener) return i;
        }
        return -1;
    }
}
