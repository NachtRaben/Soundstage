package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.TokenBucket;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntSupplier;

// The most the server sends of pictures a second, every receiver's to every viewer together; sound is never counted.
public final class UploadCap {

    public static final UploadCap SERVER = new UploadCap(() -> 0);

    public static final int NONE = 0;

    // A second of the cap may go out at once, so a keyframe never has to wait for one more second to fill.
    static final long BURST_NANOS = 1_000_000_000L;

    // Frames the cap held back count against a run for this long, which is what tells a run it does not fit.
    public static final long REFUSED_WINDOW_NANOS = 3_000_000_000L;

    private volatile IntSupplier kbps;
    private TokenBucket bucket;
    private int lastKbps = -1;
    private final Map<Object, Long> sending = new HashMap<>();
    private final Map<Object, Long> refusedAt = new HashMap<>();
    private long refused;
    static final long KEPT_RESERVE_NANOS = 250_000_000L;
    static final long KEPT_YIELD_NANOS = 1_000_000_000L;
    private static final long NEVER = Long.MIN_VALUE;
    private long viewerRefusedNanos = NEVER;

    public UploadCap(IntSupplier kbps) {
        this.kbps = kbps;
    }

    public void setting(IntSupplier kbps) {
        this.kbps = kbps;
    }

    public int kbps() {
        return Math.max(NONE, kbps.getAsInt());
    }

    public long bytesPerSecond() {
        return kbps() * 1000L / 8;
    }

    // A viewer's frame may take the bucket below empty by one frame. A kept viewer's must leave a quarter second of the
    // cap, goes none for a second after a viewer's was held back, and its refusal tells no run it does not fit.
    public synchronized boolean trySend(Object sender, long bytes, long nowNanos, boolean kept) {
        int cap = kbps();
        if (cap <= NONE) {
            lastKbps = cap;
            return true;
        }
        TokenBucket tokens = bucket(cap, nowNanos);
        double level = tokens.level(nowNanos);
        if (kept) {
            double reserve = cap * 1000.0 / 8 * KEPT_RESERVE_NANOS / 1e9;
            boolean yielding = viewerRefusedNanos != NEVER && nowNanos - viewerRefusedNanos < KEPT_YIELD_NANOS;
            if (yielding || level - bytes < reserve) return false;
            tokens.take(bytes, nowNanos);
            return true;
        }
        if (level > 0) {
            tokens.take(bytes, nowNanos);
            return true;
        }
        refused++;
        refusedAt.put(sender, nowNanos);
        viewerRefusedNanos = nowNanos;
        return false;
    }

    // A replay goes only when the bucket holds all of it: a kept group can be many seconds of the cap at once.
    public synchronized boolean tryReplay(Object sender, long bytes, long nowNanos) {
        int cap = kbps();
        if (cap <= NONE) {
            lastKbps = cap;
            return true;
        }
        return bucket(cap, nowNanos).tryTake(bytes, nowNanos);
    }

    // Full at first use and again whenever the setting changes.
    private TokenBucket bucket(int cap, long nowNanos) {
        if (bucket == null || cap != lastKbps) {
            double perSecond = cap * 1000.0 / 8;
            bucket = new TokenBucket(perSecond * BURST_NANOS / 1e9, perSecond, nowNanos);
            lastKbps = cap;
        }
        return bucket;
    }

    // Whether the cap held back one of `sender`'s frames lately.
    public synchronized boolean refusedLately(Object sender, long nowNanos) {
        Long at = refusedAt.get(sender);
        return at != null && nowNanos - at < REFUSED_WINDOW_NANOS;
    }

    public synchronized long refusedFrames() {
        return refused;
    }

    // What a sender is sending now, in bits a second, as it last measured it.
    public synchronized void sending(Object sender, long bitsPerSecond) {
        if (bitsPerSecond <= 0) sending.remove(sender);
        else sending.put(sender, bitsPerSecond);
    }

    public synchronized void forget(Object sender) {
        sending.remove(sender);
        refusedAt.remove(sender);
    }

    // What the cap leaves this sender, in bits a second, after what every other sender is sending; -1 with no cap.
    public synchronized long availableBits(Object sender) {
        int cap = kbps();
        if (cap <= NONE) return -1;
        long others = 0;
        for (Map.Entry<Object, Long> entry : sending.entrySet()) {
            if (entry.getKey() != sender) others += entry.getValue();
        }
        return Math.max(0, cap * 1000L - others);
    }

    public synchronized void reset() {
        bucket = null;
        lastKbps = -1;
        sending.clear();
        refusedAt.clear();
        refused = 0;
        viewerRefusedNanos = NEVER;
    }
}
