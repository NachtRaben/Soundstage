package com.nachtraben.soundstage.core;

import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class PcmRing {

    // Must hold the longest lead, the longest delay and the longest output latency together; the tests check the sum.
    public static final int RETAINED_FRAMES = 150;

    public static final int MAX_DELAY_FRAMES = 25;

    public static final int MAX_OUTPUT_LATENCY_FRAMES = 25;

    private static final Long BEFORE_ALL = Long.MIN_VALUE;
    private static final Long AFTER_ALL = Long.MAX_VALUE;

    private final ConcurrentSkipListMap<Long, byte[]> frames = new ConcurrentSkipListMap<>();
    // The map's own size() walks every entry; one writer at a time keeps this count beside it.
    private final AtomicInteger count = new AtomicInteger();

    private final ConcurrentSkipListMap<Long, short[]> surround = new ConcurrentSkipListMap<>();

    // The same frame decoded as one channel, kept for the speakers that play a sum of the two.
    private final ConcurrentSkipListMap<Long, short[]> mono = new ConcurrentSkipListMap<>();

    public void add(long sequence, byte[] stereoPcm) {
        add(sequence, stereoPcm, null);
    }

    public void add(long sequence, byte[] stereoPcm, short[] surroundPcm) {
        add(sequence, stereoPcm, surroundPcm, null);
    }

    public void add(long sequence, byte[] stereoPcm, short[] surroundPcm, short[] monoPcm) {
        if (monoPcm != null) {
            mono.put(sequence, monoPcm);
        } else {
            mono.remove(sequence);
        }
        if (surroundPcm != null) {
            surround.put(sequence, surroundPcm);
        } else {
            surround.remove(sequence);
        }
        if (frames.put(sequence, stereoPcm) == null) count.incrementAndGet();
        while (count.get() > RETAINED_FRAMES) {
            Map.Entry<Long, byte[]> dropped = frames.pollFirstEntry();
            if (dropped == null) break;
            count.decrementAndGet();
            surround.headMap(dropped.getKey(), true).clear();
            mono.headMap(dropped.getKey(), true).clear();
        }
    }

    public byte[] get(long sequence) {
        return frames.get(sequence);
    }

    public short[] surround(long sequence) {
        return surround.get(sequence);
    }

    public short[] mono(long sequence) {
        return mono.get(sequence);
    }

    // Every voice reads both ends every frame: a key search copies nothing, and like an entry it gives null, where
    // firstKey would throw, when a clear on another thread empties the ring first.
    public long lowestSequence() {
        Long first = frames.ceilingKey(BEFORE_ALL);
        return first == null ? -1 : first;
    }

    public long highestSequence() {
        Long last = frames.floorKey(AFTER_ALL);
        return last == null ? -1 : last;
    }

    public int size() {
        return count.get();
    }

    public boolean isEmpty() {
        return frames.isEmpty();
    }

    public void clear() {
        frames.clear();
        count.set(0);
        surround.clear();
        mono.clear();
    }
}
