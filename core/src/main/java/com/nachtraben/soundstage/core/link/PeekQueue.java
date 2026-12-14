package com.nachtraben.soundstage.core.link;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

// Reads of members' saved chunks, kept on one thread: one read of a chunk at a time, a few at once, and a chunk whose
// read failed waits longer each time. Whoever asked for a chunk is told once a read that began after the ask returns.
public final class PeekQueue<K, W> {

    public static final int IN_FLIGHT = 4;
    public static final int APPLY_PER_TICK = 16;
    public static final long REPEEK_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final long[] BACKOFF_MILLIS = {
            TimeUnit.MINUTES.toMillis(1), TimeUnit.MINUTES.toMillis(4), TimeUnit.MINUTES.toMillis(16)};

    // The waiters a returned read serves, and the table stamp taken when it began.
    public record Done<W>(Set<W> waiters, long stamp) {}

    private static final class Read<W> {
        Set<W> waiting = new LinkedHashSet<>();
        Set<W> reading = Set.of();
        boolean inFlight;
        long stamp;
        int failures;
        long notBefore;
    }

    private final Map<K, Read<W>> reads = new LinkedHashMap<>();
    private int inFlight;

    public void want(K chunk, W waiter) {
        reads.computeIfAbsent(chunk, key -> new Read<>()).waiting.add(waiter);
    }

    // The reads to begin now, oldest ask first: at most IN_FLIGHT at once, none for a chunk waiting out a failure.
    public List<K> begin(long now, long stamp) {
        List<K> out = new ArrayList<>();
        for (Map.Entry<K, Read<W>> entry : reads.entrySet()) {
            if (inFlight >= IN_FLIGHT) break;
            Read<W> read = entry.getValue();
            if (read.inFlight || read.waiting.isEmpty() || now < read.notBefore) continue;
            read.inFlight = true;
            read.reading = read.waiting;
            read.waiting = new LinkedHashSet<>();
            read.stamp = stamp;
            inFlight++;
            out.add(entry.getKey());
        }
        return out;
    }

    // A read returned. A failed one serves nobody: its waiters ask again after 1, 4, then every 16 minutes.
    public Done<W> finished(K chunk, boolean ok, long now) {
        Read<W> read = reads.get(chunk);
        if (read == null || !read.inFlight) return new Done<>(Set.of(), 0);
        read.inFlight = false;
        inFlight--;
        Set<W> served = read.reading;
        read.reading = Set.of();
        if (ok) {
            read.failures = 0;
            read.notBefore = 0;
        } else {
            read.notBefore = now + BACKOFF_MILLIS[Math.min(read.failures, BACKOFF_MILLIS.length - 1)];
            read.failures++;
            read.waiting.addAll(served);
            served = Set.of();
        }
        if (read.waiting.isEmpty()) reads.remove(chunk);
        return new Done<>(served, read.stamp);
    }

    public void forget(W waiter) {
        reads.values().removeIf(read -> {
            read.waiting.remove(waiter);
            if (read.inFlight && read.reading.contains(waiter)) {
                read.reading = new LinkedHashSet<>(read.reading);
                read.reading.remove(waiter);
            }
            return !read.inFlight && read.waiting.isEmpty();
        });
    }

    public int inFlight() {
        return inFlight;
    }

    public void clear() {
        reads.clear();
        inFlight = 0;
    }
}
