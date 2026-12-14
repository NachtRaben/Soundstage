package com.nachtraben.soundstage.client.video;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

// Painted textures the frames ask for: each released once nothing has asked for it in a while, and every one when the
// world goes, so a caption or card no display shows any more keeps nothing on the GPU. The render thread's alone.
final class IdleTextures<K, E> {
    private static final class Slot<E> {
        final E entry;
        long asked;
        long askedFrame;

        Slot(E entry) {
            this.entry = entry;
        }
    }

    private final long idleNanos;
    private final int limit;
    private final Consumer<E> release;
    private final Map<K, Slot<E>> slots = new HashMap<>();

    IdleTextures(long idleNanos, int limit, Consumer<E> release) {
        this.idleNanos = idleNanos;
        this.limit = limit;
        this.release = release;
    }

    // Null when the limit is held by entries this frame asked for: releasing one of them for a newcomer would make a
    // crowd larger than the limit remake every entry each frame, and none would ever show.
    @Nullable E ask(K key, Function<K, E> make, long frame, long nowNanos) {
        Slot<E> slot = slots.get(key);
        if (slot == null) {
            if (slots.size() >= limit && !releaseLeastRecent(frame)) return null;
            slot = new Slot<>(make.apply(key));
            slots.put(key, slot);
        }
        slot.asked = nowNanos;
        slot.askedFrame = frame;
        return slot.entry;
    }

    // Past the limit the texture asked for longest ago goes first, so a crowd of displays cannot hold without bound.
    private boolean releaseLeastRecent(long frame) {
        K oldest = null;
        long oldestAsked = Long.MAX_VALUE;
        for (Map.Entry<K, Slot<E>> entry : slots.entrySet()) {
            Slot<E> slot = entry.getValue();
            if (slot.askedFrame != frame && slot.asked < oldestAsked) {
                oldestAsked = slot.asked;
                oldest = entry.getKey();
            }
        }
        if (oldest == null) return false;
        release.accept(slots.remove(oldest).entry);
        return true;
    }

    void tick(long nowNanos) {
        Iterator<Slot<E>> it = slots.values().iterator();
        while (it.hasNext()) {
            Slot<E> slot = it.next();
            if (nowNanos - slot.asked <= idleNanos) continue;
            release.accept(slot.entry);
            it.remove();
        }
    }

    void releaseIf(Predicate<K> gone) {
        Iterator<Map.Entry<K, Slot<E>>> it = slots.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<K, Slot<E>> entry = it.next();
            if (!gone.test(entry.getKey())) continue;
            release.accept(entry.getValue().entry);
            it.remove();
        }
    }

    void clear() {
        releaseIf(key -> true);
    }

    boolean isEmpty() {
        return slots.isEmpty();
    }
}
