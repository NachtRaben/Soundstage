package com.nachtraben.soundstage.core;

// An allowance that refills at a steady rate up to its capacity, in whatever it counts. A clock that stands still or
// runs back adds nothing, and a long gap fills it no further than its capacity. One thread uses it at a time.
public final class TokenBucket {
    private final double capacity;
    private final double perSecond;
    private double level;
    private long refilledNanos;

    // Full at `nowNanos`.
    public TokenBucket(double capacity, double perSecond, long nowNanos) {
        if (!(capacity > 0) || !(perSecond > 0)) {
            throw new IllegalArgumentException("capacity " + capacity + ", rate " + perSecond);
        }
        this.capacity = capacity;
        this.perSecond = perSecond;
        this.level = capacity;
        this.refilledNanos = nowNanos;
    }

    public double level(long nowNanos) {
        long elapsed = nowNanos - refilledNanos;
        if (elapsed > 0) {
            level = Math.min(capacity, level + elapsed * perSecond / 1e9);
            refilledNanos = nowNanos;
        }
        return level;
    }

    // Takes `amount` only when the bucket holds all of it.
    public boolean tryTake(double amount, long nowNanos) {
        if (level(nowNanos) < amount) return false;
        level -= amount;
        return true;
    }

    // Takes `amount` whatever the bucket holds, which may leave it below empty until the rate pays it back.
    public void take(double amount, long nowNanos) {
        level = level(nowNanos) - amount;
    }
}
