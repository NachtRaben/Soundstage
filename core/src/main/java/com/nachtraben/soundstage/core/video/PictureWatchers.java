package com.nachtraben.soundstage.core.video;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PictureWatchers {

    // A client shows a picture 500 to 600 ms behind the relay's position, so the kept group must start before that.
    public static final long KEEP_BEHIND_MILLIS = 1000;

    // Only a player looking this long without a break decides the picture's form or shares the bandwidth: one
    // turning past a display, or glancing back for a moment, changes nothing for the room.
    public static final long COUNT_AFTER_NANOS = 2_000_000_000L;

    // Nobody sent pictures for this long: the server stops a copy nobody sees until a player is counted again.
    public static final long UNWATCHED_NANOS = 300_000_000_000L;

    static final int REPLAY_BURST = 2;
    static final long REPLAY_INTERVAL_NANOS = 2_000_000_000L;

    // After a player's first, replays are held to this share of what the picture itself sends a second, so one
    // flipping its watch on and off costs a quarter more than watching, however often it flips.
    public static final double REPLAY_SHARE = 0.25;
    static final long REPLAY_FLOOR_BYTES_PER_SECOND = 64L << 10;
    // A player out of range for less than this keeps their budget, so stepping out and back buys no whole replay.
    // Two minutes of a picture costs far more than one replay of a group under 30 s of it, so that bound still holds.
    public static final long BUDGET_KEPT_NANOS = 120_000_000_000L;
    static final long SWEEP_NANOS = 10_000_000_000L;

    private final Map<UUID, Watcher> watching = new HashMap<>();
    private final Map<UUID, Budget> budgets = new HashMap<>();
    private long sweptNanos = Long.MIN_VALUE;
    // Since when nobody has been sent pictures; a relay's first poll starts it.
    private long emptySinceNanos = Long.MIN_VALUE;

    private final KeptGroup cache;

    public PictureWatchers() {
        this(new HeldBytes(Long.MAX_VALUE).part());
    }

    // `held` counts what every relay on the server holds, so the pictures kept for new watchers have one bound.
    PictureWatchers(HeldBytes.Part held) {
        cache = new KeptGroup(held);
    }

    // True when the player starts or stops being sent pictures. A keep never starts them, and viewing again after
    // one starts the count again.
    public boolean request(UUID player, Watching state, long nowNanos) {
        Watcher watcher = watching.get(player);
        if (state == Watching.STOPPED) return removed(player, nowNanos);
        if (watcher == null) {
            if (state == Watching.KEPT) return false;
            watching.put(player, new Watcher(nowNanos));
            return true;
        }
        if (state == Watching.VIEWING && watcher.kept) watcher.viewingSince = nowNanos;
        watcher.kept = state == Watching.KEPT;
        return false;
    }

    // Sent pictures: looking at a display, or kept.
    public boolean watching(UUID player) {
        return watching.containsKey(player);
    }

    public boolean kept(UUID player) {
        Watcher watcher = watching.get(player);
        return watcher != null && watcher.kept;
    }

    // Looking for COUNT_AFTER_NANOS without a break.
    public boolean counted(UUID player, long nowNanos) {
        Watcher watcher = watching.get(player);
        return watcher != null && !watcher.kept && nowNanos - watcher.viewingSince >= COUNT_AFTER_NANOS;
    }

    // Nobody sent pictures for UNWATCHED_NANOS: no one viewing or kept.
    public boolean unwatched(long nowNanos) {
        return watching.isEmpty() && emptySinceNanos != Long.MIN_VALUE
                && nowNanos - emptySinceNanos >= UNWATCHED_NANOS;
    }

    // Some player decides the picture's form now, as counted() says.
    public boolean anyCounted(long nowNanos) {
        for (Watcher watcher : watching.values()) {
            if (!watcher.kept && nowNanos - watcher.viewingSince >= COUNT_AFTER_NANOS) return true;
        }
        return false;
    }

    private boolean removed(UUID player, long nowNanos) {
        if (watching.remove(player) == null) return false;
        if (watching.isEmpty()) emptySinceNanos = nowNanos;
        return true;
    }

    // The player left the picture's range or the server; their budget stays a while, as they may come straight back.
    public void forget(UUID player, long nowNanos) {
        removed(player, nowNanos);
        Budget left = budgets.get(player);
        if (left != null) left.leftNanos = nowNanos;
        dropExpired(nowNanos);
    }

    // Budgets of players who left go once expired, even when nobody else leaves this receiver's range after them.
    public void sweep(long nowNanos) {
        if (emptySinceNanos == Long.MIN_VALUE) emptySinceNanos = nowNanos;
        if (sweptNanos != Long.MIN_VALUE && nowNanos - sweptNanos < SWEEP_NANOS) return;
        dropExpired(nowNanos);
    }

    private void dropExpired(long nowNanos) {
        sweptNanos = nowNanos;
        budgets.entrySet().removeIf(budget -> !watching.containsKey(budget.getKey())
                && budget.getValue().expired(nowNanos));
    }

    // A replay of `bytes` to this player now, the live pictures sending `liveBytesPerSecond`.
    public boolean mayReplay(UUID player, long bytes, long nowNanos, long liveBytesPerSecond) {
        Budget budget = budgets.get(player);
        if (budget == null || budget.expired(nowNanos)) {
            budget = new Budget(nowNanos);
            budgets.put(player, budget);
        }
        budget.refill(nowNanos, liveBytesPerSecond, bytes);
        if (budget.replays < 1) return false;
        if (budget.used && budget.bytes < bytes) return false;
        budget.replays--;
        if (budget.used) budget.bytes -= bytes;
        budget.used = true;
        return true;
    }

    public void sent(long ptsMillis, boolean keyframe, boolean afterGap, byte[] data) {
        cache.add(ptsMillis, keyframe, afterGap, data);
    }

    public void keepFrom(long positionMillis) {
        cache.keepFrom(positionMillis, KEEP_BEHIND_MILLIS);
    }

    public void dropPictures() {
        cache.clear();
    }

    public List<KeptGroup.Picture> pictures() {
        return cache.pictures();
    }

    public void clear() {
        watching.clear();
        budgets.clear();
        dropPictures();
    }

    private static final class Watcher {
        long viewingSince;
        boolean kept;

        Watcher(long nowNanos) {
            viewingSince = nowNanos;
        }
    }

    private static final class Budget {
        double replays = REPLAY_BURST;
        double bytes;
        boolean used;
        long refilledNanos;
        long leftNanos;

        Budget(long nowNanos) {
            refilledNanos = nowNanos;
            leftNanos = nowNanos;
        }

        boolean expired(long nowNanos) {
            return nowNanos - Math.max(refilledNanos, leftNanos) >= BUDGET_KEPT_NANOS;
        }

        // Bytes gather only up to the replay asked for, so time spent away never buys a burst of replays later.
        void refill(long nowNanos, long liveBytesPerSecond, long wanted) {
            long elapsed = nowNanos - refilledNanos;
            if (elapsed <= 0) return;
            replays = Math.min(REPLAY_BURST, replays + (double) elapsed / REPLAY_INTERVAL_NANOS);
            double rate = Math.max(REPLAY_FLOOR_BYTES_PER_SECOND, liveBytesPerSecond * REPLAY_SHARE);
            bytes = Math.min(Math.max(bytes, wanted), bytes + rate * elapsed / 1e9);
            refilledNanos = nowNanos;
        }
    }
}
