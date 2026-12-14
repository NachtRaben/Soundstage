package com.nachtraben.soundstage.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

// Silence one receiver's speakers played in place of sound, kept per speaker for a window that opens at the first.
public final class SilenceTally {

    public static final long WINDOW_NANOS = 10_000_000_000L;

    public record Window(int speakers, long mostMillis, long mostLateMillis, long mostDropouts) {

        public String describe(String receiver, long leadMillis) {
            return String.format(Locale.ROOT, "client sound for %s played silence on %d speaker%s in the "
                            + "last 10 s: up to %d ms each, of which up to %d ms in place of sound that arrived late, "
                            + "and up to %d dropout%s each; lead %d ms.", receiver, speakers, speakers == 1 ? "" : "s",
                    mostMillis, mostLateMillis, mostDropouts, mostDropouts == 1 ? "" : "s", leadMillis);
        }
    }

    private static final class Speaker {
        long millis;
        long lateMillis;
        long dropouts;
    }

    private final Map<Object, Speaker> speakers = new HashMap<>();
    private long openedNanos;
    private Window last;

    public synchronized void silence(Object speaker, long waitedMillis, long lateMillis, long nowNanos) {
        Speaker entry = speaker(speaker, nowNanos);
        entry.millis += waitedMillis + lateMillis;
        entry.lateMillis += lateMillis;
    }

    public synchronized void dropout(Object speaker, long nowNanos) {
        speaker(speaker, nowNanos).dropouts++;
    }

    private Speaker speaker(Object speaker, long nowNanos) {
        if (speakers.isEmpty()) openedNanos = nowNanos;
        return speakers.computeIfAbsent(speaker, key -> new Speaker());
    }

    // The window's figures once it has run its length; the next silence opens a new one. Null until then.
    public synchronized Window close(long nowNanos) {
        if (speakers.isEmpty() || nowNanos - openedNanos < WINDOW_NANOS) return null;
        long most = 0, mostLate = 0, mostDropouts = 0;
        for (Speaker entry : speakers.values()) {
            most = Math.max(most, entry.millis);
            mostLate = Math.max(mostLate, entry.lateMillis);
            mostDropouts = Math.max(mostDropouts, entry.dropouts);
        }
        last = new Window(speakers.size(), most, mostLate, mostDropouts);
        speakers.clear();
        return last;
    }

    public synchronized Window last() {
        return last;
    }

    public synchronized boolean open() {
        return !speakers.isEmpty();
    }
}
