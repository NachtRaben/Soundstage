package com.nachtraben.soundstage.core.video;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

// Each picture cue packed for sending once, on a worker, for every viewer and relay. Kept by the cue's key, so a cue's
// pixels are not held once it is packed; what is kept is bounded in bytes and in entries.
public final class PictureWires {
    public static final long SERVER_BYTES = 16L * 1024 * 1024;
    public static final int MAX_PACKING = 64;
    public static final int MAX_KEPT = 4096;
    private static final Object PACKING = new Object();
    private static final Object REFUSED = new Object();

    public enum State { PACKING, REFUSED, READY }

    private final Executor worker;
    private final long limit;
    private final Map<Long, Object> packed = new LinkedHashMap<>(64, 0.75f, true);
    private long held;
    private int packing;
    private long refused;

    public PictureWires(Executor worker, long limit) {
        this.worker = worker;
        this.limit = limit;
    }

    public synchronized State state(SubtitleCue cue) {
        Long key = cue.key();
        Object entry = packed.get(key);
        if (entry == null) {
            if (packing >= MAX_PACKING) return State.PACKING;
            packed.put(key, PACKING);
            packing++;
            try {
                worker.execute(() -> packed(key, pack(cue)));
            } catch (RejectedExecutionException e) {
                packed.remove(key);
                packing--;
            }
            entry = packed.get(key);
        }
        if (entry == null || entry == PACKING) return State.PACKING;
        return entry == REFUSED ? State.REFUSED : State.READY;
    }

    public synchronized PictureWire wire(SubtitleCue cue) {
        return packed.get(cue.key()) instanceof PictureWire wire ? wire : null;
    }

    // A cue that cannot be packed is refused, so its entry never waits as packing for good.
    private static PictureWire pack(SubtitleCue cue) {
        try {
            return PictureWire.of(cue);
        } catch (RuntimeException e) {
            return null;
        }
    }

    synchronized int kept() {
        return packed.size();
    }

    public synchronized long held() {
        return held;
    }

    public synchronized long refused() {
        return refused;
    }

    private synchronized void packed(Long key, PictureWire wire) {
        packing--;
        if (packed.get(key) != PACKING) return;
        if (wire == null) {
            refused++;
            packed.put(key, REFUSED);
        } else {
            packed.put(key, wire);
            held += wire.bytes();
        }
        Iterator<Map.Entry<Long, Object>> eldest = packed.entrySet().iterator();
        while ((held > limit || packed.size() > MAX_KEPT) && eldest.hasNext()) {
            Object entry = eldest.next().getValue();
            if (entry == PACKING) continue;
            if (entry instanceof PictureWire old) held -= old.bytes();
            eldest.remove();
        }
    }
}
