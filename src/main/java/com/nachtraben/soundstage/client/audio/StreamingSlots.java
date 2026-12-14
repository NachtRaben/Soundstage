package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;

import java.util.concurrent.atomic.AtomicLong;

// The sound engine's streaming slots: how many it has, and how many it has given back, so a speaker it had none for
// waits for the next one.
public final class StreamingSlots {

    private static final AtomicLong RELEASED = new AtomicLong();
    // Until an engine has started, the pool the game had before it was raised.
    private static volatile int pool = 32;

    private StreamingSlots() {
    }

    public static long released() {
        return RELEASED.get();
    }

    // On the sound thread, as the engine frees a streaming source, and when a sound engine starts with fresh ones.
    public static void freed() {
        RELEASED.incrementAndGet();
    }

    // At each sound engine's start, from the pool it made.
    public static void pool(int streaming) {
        pool = streaming;
    }

    public static int voiceSlots() {
        return AcousticsData.current().voices().slotsFor(pool);
    }
}
