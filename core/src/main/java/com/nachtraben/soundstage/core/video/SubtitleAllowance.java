package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.TokenBucket;

import java.util.HashMap;
import java.util.Map;

// Each viewer's bytes of subtitle pictures: a steady rate and a burst, refilled by time alone, so a new choice, track
// or language buys no more.
public final class SubtitleAllowance<V> {
    public static final long BYTES_PER_SECOND = 512 * 1024;
    public static final long BURST_BYTES = 1024 * 1024;

    private final long perSecond;
    private final long burst;
    private final Map<V, TokenBucket> viewers = new HashMap<>();

    public SubtitleAllowance() {
        this(BYTES_PER_SECOND, BURST_BYTES);
    }

    public SubtitleAllowance(long perSecond, long burst) {
        this.perSecond = perSecond;
        this.burst = burst;
    }

    public synchronized boolean affords(V viewer, long bytes, long nowNanos) {
        return bucket(viewer, nowNanos).level(nowNanos) >= bytes;
    }

    public synchronized void spend(V viewer, long bytes, long nowNanos) {
        bucket(viewer, nowNanos).take(bytes, nowNanos);
    }

    public synchronized void forget(V viewer) {
        viewers.remove(viewer);
    }

    private TokenBucket bucket(V viewer, long nowNanos) {
        TokenBucket bucket = viewers.get(viewer);
        if (bucket == null) {
            bucket = new TokenBucket(burst, perSecond, nowNanos);
            viewers.put(viewer, bucket);
        }
        return bucket;
    }
}
