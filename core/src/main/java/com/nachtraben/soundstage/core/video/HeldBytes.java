package com.nachtraben.soundstage.core.video;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

// The pictures every relay on a server holds, queued and kept, against one bound, and how many relays hold any.
public final class HeldBytes {

    private final AtomicLong total = new AtomicLong();
    private final AtomicInteger holders = new AtomicInteger();
    private final long most;
    private final long ceiling;

    public HeldBytes(long most) {
        this.most = most;
        // Relays under their share keep taking pictures past the bound; past twice it every relay gives some up.
        this.ceiling = most > Long.MAX_VALUE / 2 ? Long.MAX_VALUE : most * 2;
    }

    public long total() {
        return total.get();
    }

    public long most() {
        return most;
    }

    public long ceiling() {
        return ceiling;
    }

    Part part() {
        return new Part();
    }

    // One relay's own pictures, changed only under that relay's lock.
    final class Part {
        private long mine;

        void add(long bytes) {
            long before = mine;
            mine += bytes;
            total.addAndGet(bytes);
            if (before <= 0 && mine > 0) {
                holders.incrementAndGet();
            } else if (before > 0 && mine <= 0) {
                holders.decrementAndGet();
            }
        }

        // Over the bound, only a relay holding more than the mean of the relays holding pictures gives some up,
        // from its queue and its kept group alike.
        boolean overShare() {
            long all = total.get();
            if (all <= most) return false;
            if (all > ceiling) return true;
            return mine * holders.get() > all;
        }
    }
}
