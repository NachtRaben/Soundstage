package com.nachtraben.soundstage.core.video;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

// Wakes every waiting thread without a lock, so the signalling thread returns at once. A waiter marks the signals
// before it checks its condition, so a signal that comes between the check and the wait still ends the wait.
public final class Wakeup {

    private final AtomicLong signals = new AtomicLong();
    private final CopyOnWriteArrayList<Thread> waiters = new CopyOnWriteArrayList<>();

    public void signal() {
        signals.incrementAndGet();
        waiters.forEach(LockSupport::unpark);
    }

    public long mark() {
        return signals.get();
    }

    // True when signalled since the mark, false when the time ran out.
    public boolean await(long mark, long millis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        Thread self = Thread.currentThread();
        waiters.add(self);
        try {
            while (signals.get() == mark) {
                long left = deadline - System.nanoTime();
                if (left <= 0) return false;
                LockSupport.parkNanos(this, left);
                if (Thread.interrupted()) throw new InterruptedException();
            }
            return true;
        } finally {
            waiters.remove(self);
        }
    }
}
