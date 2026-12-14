package com.nachtraben.soundstage.core.acoustics;

// The server's limit on how far a receiver's sound is sent, in blocks: 0 turns it off, otherwise MIN to MAX.
public final class ReachLimit {
    public static final int OFF = 0;
    public static final int MIN = 16;
    public static final int MAX = 1024;
    public static final int DEFAULT = 1000;

    private ReachLimit() {
    }

    public static boolean valid(int blocks) {
        return blocks == OFF || blocks >= MIN && blocks <= MAX;
    }

    // A value read from a file as written: anything under the minimum but above off counts as the minimum.
    public static int of(int blocks) {
        if (blocks <= OFF) return OFF;
        return Math.max(MIN, Math.min(MAX, blocks));
    }

    // The cap the per-speaker falloff model takes: the limit, or with none the widest the setting allows.
    public static int capBlocks(int limit) {
        return limit == OFF ? MAX : of(limit);
    }
}
