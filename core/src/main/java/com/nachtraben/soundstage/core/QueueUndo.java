package com.nachtraben.soundstage.core;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

// The queue as it stood before one Clear, Remove or Stop, kept a few seconds so the player can put it back. One per
// receiver, the newest only; only that player may put it back, and only while nothing else has changed the queue.
public final class QueueUndo {
    public static final long KEEP_NANOS = 10_000_000_000L;
    private static final AtomicLong NEXT_TOKEN = new AtomicLong(1);

    public enum Outcome { RESTORED, CHANGED, GONE, REFUSED }

    public record Taken(Outcome outcome, TrackQueue.Saved saved) {}

    private TrackQueue.Saved before;
    private UUID by;
    private long token;
    private long revisionAfter;
    private long expiresAt;

    // The token a client names to undo the change, or 0 when the change left the queue as it was.
    public synchronized long offer(TrackQueue.Saved before, long revisionAfter, UUID by, long now) {
        if (before.revision() == revisionAfter) return 0;
        this.before = before;
        this.by = by;
        this.revisionAfter = revisionAfter;
        this.expiresAt = now + KEEP_NANOS;
        this.token = NEXT_TOKEN.getAndIncrement();
        return token;
    }

    // What to put back for this token. A put-back or a change since lets the snapshot go; another token leaves it.
    public synchronized Taken take(long token, UUID player, long revisionNow, long now) {
        expire(now);
        if (before == null || token != this.token) return new Taken(Outcome.GONE, null);
        if (!by.equals(player)) return new Taken(Outcome.REFUSED, null);
        if (revisionNow != revisionAfter) {
            forget();
            return new Taken(Outcome.CHANGED, null);
        }
        TrackQueue.Saved saved = before;
        forget();
        return new Taken(Outcome.RESTORED, saved);
    }

    // Lets the snapshot go once its seconds are up, so a receiver holds no old queue copy.
    public synchronized void expire(long now) {
        if (before != null && now - expiresAt >= 0) forget();
    }

    private void forget() {
        before = null;
        by = null;
        token = 0;
    }
}
