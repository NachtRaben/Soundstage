package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

// The source new work takes. A source replaced while something still uses it is shut down as its last use ends, so a
// run already going finishes on what it has.
public final class CurrentSource<T extends AudioSourceManager> {
    private final Map<T, Integer> uses = new IdentityHashMap<>();
    private T current;
    private boolean closed;

    public CurrentSource() {
    }

    public CurrentSource(T first) {
        current = first;
    }

    public synchronized T get() {
        return current;
    }

    public synchronized boolean closed() {
        return closed;
    }

    // Nothing is lent once closed: the source may already be shut down.
    public synchronized Use<T> use() {
        if (closed) throw new IllegalStateException("closed");
        if (current == null) throw new IllegalStateException("no source yet");
        uses.merge(current, 1, Integer::sum);
        return new Use<>(this, current);
    }

    // Once closed, the replacement is shut down instead of taking over.
    public void replace(T replacement) {
        T retired;
        synchronized (this) {
            if (closed) {
                retired = replacement;
            } else {
                retired = current == replacement || uses.containsKey(current) ? null : current;
                current = replacement;
            }
        }
        if (retired != null) retired.shutdown();
    }

    // The current source is shut down now, or as its last use ends.
    public void close() {
        T unused;
        synchronized (this) {
            if (closed) return;
            closed = true;
            unused = current != null && !uses.containsKey(current) ? current : null;
        }
        if (unused != null) unused.shutdown();
    }

    private void release(T source) {
        synchronized (this) {
            int left = uses.get(source) - 1;
            if (left > 0) {
                uses.put(source, left);
                return;
            }
            uses.remove(source);
            if (source == current && !closed) return;
        }
        source.shutdown();
    }

    public static final class Use<T extends AudioSourceManager> implements AutoCloseable {
        private final CurrentSource<T> holder;
        private final T source;
        private final AtomicBoolean ended = new AtomicBoolean();

        private Use(CurrentSource<T> holder, T source) {
            this.holder = holder;
            this.source = source;
        }

        public T source() {
            return source;
        }

        @Override
        public void close() {
            if (ended.compareAndSet(false, true)) holder.release(source);
        }
    }
}
