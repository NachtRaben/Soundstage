package com.nachtraben.soundstage.core.video;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

// Lets a log line through once for each key in an interval, and counts the ones held back for the next.
public final class QuietLog<K> {

    private static final long NEVER = Long.MIN_VALUE;

    private static final class Seen {
        long lastNanos = NEVER;
        long held;
    }

    private final long intervalNanos;
    private final Map<K, Seen> seen = new ConcurrentHashMap<>();

    public QuietLog(long intervalNanos) {
        this.intervalNanos = intervalNanos;
    }

    // -1 when the line is held back; otherwise how many were held back since the last one let through.
    public long tryLog(K key, long nowNanos) {
        long[] answer = {-1};
        seen.compute(key, (k, entry) -> {
            if (entry == null) entry = new Seen();
            if (entry.lastNanos == NEVER || nowNanos - entry.lastNanos >= intervalNanos) {
                answer[0] = entry.held;
                entry.held = 0;
                entry.lastNanos = nowNanos;
            } else {
                entry.held++;
            }
            return entry;
        });
        return answer[0];
    }

    public void forgetIf(Predicate<K> which) {
        seen.keySet().removeIf(which);
    }
}
