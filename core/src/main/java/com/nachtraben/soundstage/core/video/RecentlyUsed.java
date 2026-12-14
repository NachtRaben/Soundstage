package com.nachtraben.soundstage.core.video;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.ToLongFunction;

// Entries kept within a weight in all, the least recently used first out; each one dropped is handed to dropped.
public final class RecentlyUsed<K, V> {

    private static final class Entry<V> {
        final V value;
        long usedAt;

        Entry(V value) {
            this.value = value;
        }
    }

    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final long limit;
    private final ToLongFunction<V> weight;
    private final BiConsumer<K, V> dropped;

    public RecentlyUsed(long limit, ToLongFunction<V> weight, BiConsumer<K, V> dropped) {
        this.limit = limit;
        this.weight = weight;
        this.dropped = dropped;
    }

    public V get(K key, long nowNanos) {
        Entry<V> entry = entries.get(key);
        if (entry == null) return null;
        entry.usedAt = nowNanos;
        return entry.value;
    }

    public V use(K key, Function<K, V> make, long nowNanos) {
        Entry<V> entry = entries.computeIfAbsent(key, k -> new Entry<>(make.apply(k)));
        entry.usedAt = nowNanos;
        return entry.value;
    }

    // Drops the least recently used until the rest fit, never one used within keepNanos; false if they still do not.
    public boolean trim(long nowNanos, long keepNanos) {
        long total = 0;
        for (Entry<V> entry : entries.values()) total += weight.applyAsLong(entry.value);
        Iterator<Map.Entry<K, Entry<V>>> it = entries.entrySet().iterator();
        while (total > limit && it.hasNext()) {
            Map.Entry<K, Entry<V>> eldest = it.next();
            if (nowNanos - eldest.getValue().usedAt <= keepNanos) break;
            total -= weight.applyAsLong(eldest.getValue().value);
            it.remove();
            dropped.accept(eldest.getKey(), eldest.getValue().value);
        }
        return total <= limit;
    }

    public void dropIdle(long nowNanos, long idleNanos) {
        Iterator<Map.Entry<K, Entry<V>>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<K, Entry<V>> eldest = it.next();
            if (nowNanos - eldest.getValue().usedAt <= idleNanos) break;
            it.remove();
            dropped.accept(eldest.getKey(), eldest.getValue().value);
        }
    }

    public void clear() {
        for (Map.Entry<K, Entry<V>> entry : entries.entrySet()) dropped.accept(entry.getKey(), entry.getValue().value);
        entries.clear();
    }

    public int size() {
        return entries.size();
    }

    public boolean contains(K key) {
        return entries.containsKey(key);
    }
}
