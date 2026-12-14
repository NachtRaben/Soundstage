package com.nachtraben.soundstage.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class BakeRetention {

    public static final long IDLE_NANOS = 10_000_000_000L;
    public static final long BYTE_LIMIT = 256L << 20;

    public static class Entry {
        private long drawnFrame;
        private long drawnNanos;
        private long bytes;
        private int index = -1;

        public final long bytes() {
            return bytes;
        }

        public final boolean kept() {
            return index >= 0;
        }
    }

    private static final Comparator<Entry> OLDEST_FIRST = Comparator.comparingLong(entry -> entry.drawnNanos);

    private final long idleNanos;
    private final long byteLimit;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> candidates = new ArrayList<>();
    private long frame;
    private long bytes;
    private boolean inViewOverLimit;

    public BakeRetention() {
        this(IDLE_NANOS, BYTE_LIMIT);
    }

    public BakeRetention(long idleNanos, long byteLimit) {
        this.idleNanos = idleNanos;
        this.byteLimit = byteLimit;
    }

    public void add(Entry entry, long entryBytes) {
        if (entry.kept()) throw new IllegalStateException("entry is already kept");
        entry.bytes = entryBytes;
        entry.drawnFrame = frame;
        entry.index = entries.size();
        entries.add(entry);
        bytes += entryBytes;
    }

    // A kept entry's new weight, for what it holds beyond its first bake, such as a moving part's buffers made later.
    public void resize(Entry entry, long entryBytes) {
        if (!entry.kept()) return;
        bytes += entryBytes - entry.bytes;
        entry.bytes = entryBytes;
    }

    public void drawn(Entry entry) {
        entry.drawnFrame = frame;
    }

    // Moves every entry the cache should close now into `closing`, oldest first among the over-limit ones.
    public void sweep(long nowNanos, List<Entry> closing) {
        long keepFrom = frame - 1;
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            if (entry.drawnFrame == frame) {
                entry.drawnNanos = nowNanos;
            } else if (entry.drawnFrame < keepFrom && nowNanos - entry.drawnNanos > idleNanos) {
                remove(entry);
                closing.add(entry);
            }
        }
        if (bytes > byteLimit) closeOldest(keepFrom, closing);
        inViewOverLimit = bytes > byteLimit;
        frame++;
    }

    private void closeOldest(long keepFrom, List<Entry> closing) {
        candidates.clear();
        for (int i = 0, n = entries.size(); i < n; i++) {
            Entry entry = entries.get(i);
            if (entry.drawnFrame < keepFrom) candidates.add(entry);
        }
        candidates.sort(OLDEST_FIRST);
        for (int i = 0, n = candidates.size(); i < n && bytes > byteLimit; i++) {
            Entry entry = candidates.get(i);
            remove(entry);
            closing.add(entry);
        }
        candidates.clear();
    }

    public void removeAll(List<Entry> closing) {
        closing.addAll(entries);
        for (Entry entry : entries) entry.index = -1;
        entries.clear();
        bytes = 0;
    }

    private void remove(Entry entry) {
        int index = entry.index;
        Entry last = entries.remove(entries.size() - 1);
        if (last != entry) {
            entries.set(index, last);
            last.index = index;
        }
        entry.index = -1;
        bytes -= entry.bytes;
    }

    public boolean inViewOverLimit() {
        return inViewOverLimit;
    }

    public long bytes() {
        return bytes;
    }

    public int size() {
        return entries.size();
    }
}
