package com.nachtraben.soundstage.client.video;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

// Native buffers of one size, filled on one thread and given back by the thread that uploads them, so a card's step
// reuses the few it has in flight instead of allocating new ones.
final class NativeBuffers {
    private final int bytes;
    private final int keep;
    private final Queue<ByteBuffer> free = new ConcurrentLinkedQueue<>();
    private volatile boolean closed;

    NativeBuffers(int bytes, int keep) {
        this.bytes = bytes;
        this.keep = keep;
    }

    ByteBuffer take() {
        ByteBuffer buffer = free.poll();
        return buffer == null ? MemoryUtil.memAlloc(bytes) : buffer.clear();
    }

    // A buffer back from its upload: kept for a later step, or freed past the few in flight and once closed.
    void give(ByteBuffer buffer) {
        if (closed || buffer.capacity() != bytes || free.size() >= keep) {
            MemoryUtil.memFree(buffer);
            return;
        }
        free.add(buffer);
        // A close between the check and the add would otherwise leave this one behind.
        if (closed) drain();
    }

    void close() {
        closed = true;
        drain();
    }

    private void drain() {
        for (ByteBuffer buffer = free.poll(); buffer != null; buffer = free.poll()) MemoryUtil.memFree(buffer);
    }
}
