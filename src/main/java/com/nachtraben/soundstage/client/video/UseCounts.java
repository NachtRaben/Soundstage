package com.nachtraben.soundstage.client.video;

import java.util.HashMap;
import java.util.Map;

// How many hosts draw something for each key; the last one to give a use back is told, so it can drop the key's things.
final class UseCounts<K> {
    private final Map<K, Integer> uses = new HashMap<>();

    void take(K key) {
        uses.merge(key, 1, Integer::sum);
    }

    // True when no use of the key is left.
    boolean give(K key) {
        Integer left = uses.get(key);
        if (left == null) return true;
        if (left > 1) {
            uses.put(key, left - 1);
            return false;
        }
        uses.remove(key);
        return true;
    }

    void clear() {
        uses.clear();
    }
}
