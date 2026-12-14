package com.nachtraben.soundstage.network;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// Asking again for something already asked for since the last drain asks for nothing more.
public final class Coalescer<K> {
    private final Set<K> pending = new LinkedHashSet<>();

    public synchronized boolean add(K key) {
        return pending.add(key);
    }

    public synchronized List<K> drain() {
        List<K> out = new ArrayList<>(pending);
        pending.clear();
        return out;
    }

    public synchronized void clear() {
        pending.clear();
    }
}
