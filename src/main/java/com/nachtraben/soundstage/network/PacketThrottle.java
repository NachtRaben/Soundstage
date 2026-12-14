package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.Lifetimes;
import dev.armadeus.armalib.platform.network.PlayerBudgets;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class PacketThrottle {

    public enum Kind {
        SUBTITLE_CHOICE,
        SUBTITLE_LANGUAGE,
        FIT_MODE,
        VIDEO_STATS_REQUEST,
        SPEAKER_SETTING,
        PORTABLE_USE,
        PORTABLE_HANDOFF
    }

    static final long MIN_INTERVAL_MS = 250;
    // The clocks one player may hold at once: more places within one interval are a client naming them on purpose.
    static final int MAX_CLOCKS_PER_PLAYER = 64;

    // sub tells apart what one player sends at once, such as one setting of each of several speakers. A slot is a Kind
    // held to one request an interval, or a ClientBudget whose latest request waits for the budget.
    private record Slot(Enum<?> kind, long sub) {}

    private static final class Clocks {
        private final Map<Slot, Long> acceptedAt = new HashMap<>();
        private final Map<Slot, Runnable> held = new HashMap<>();

        synchronized boolean tryAcquire(Slot slot, long nowMillis) {
            Long previous = acceptedAt.get(slot);
            if (previous != null && nowMillis - previous < MIN_INTERVAL_MS) return false;
            if (previous == null && acceptedAt.size() >= MAX_CLOCKS_PER_PLAYER) {
                acceptedAt.values().removeIf(at -> nowMillis - at >= MIN_INTERVAL_MS);
                if (acceptedAt.size() >= MAX_CLOCKS_PER_PLAYER) return false;
            }
            acceptedAt.put(slot, nowMillis);
            return true;
        }

        // Holds `again` as the slot's latest: true when none waited, so its retry is yet to be scheduled; false when
        // it replaced the one waiting or the player holds too many.
        synchronized boolean hold(Slot slot, Runnable again) {
            if (held.containsKey(slot)) {
                held.put(slot, again);
                return false;
            }
            if (held.size() >= MAX_CLOCKS_PER_PLAYER) return false;
            held.put(slot, again);
            return true;
        }

        synchronized long untilInterval(Slot slot, long nowMillis) {
            Long last = acceptedAt.get(slot);
            return last == null ? 0 : Math.max(0, last + MIN_INTERVAL_MS - nowMillis);
        }

        synchronized Runnable release(Slot slot) {
            return held.remove(slot);
        }

        synchronized void dropHeld() {
            held.clear();
        }
    }

    private static final Map<UUID, Clocks> clocks = new ConcurrentHashMap<>();
    private static final LifetimeExecutor<ScheduledExecutorService> RETRY = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Packet-Throttle", LifetimeExecutor::scheduled);

    static {
        PlayerBudgets.forgetOnLeave(PacketThrottle::forget);
    }

    private PacketThrottle() {}

    public static boolean tryAcquire(Kind kind, UUID player, long nowMillis) {
        return tryAcquire(kind, player, 0, nowMillis);
    }

    static boolean tryAcquire(Kind kind, UUID player, long sub, long nowMillis) {
        return clocks.computeIfAbsent(player, id -> new Clocks()).tryAcquire(new Slot(kind, sub), nowMillis);
    }

    static boolean acquireOrHoldLatest(Kind kind, UUID player, long nowMillis, Runnable again) {
        return acquireOrHoldLatest(kind, player, 0, nowMillis, again);
    }

    static boolean acquireOrHoldLatest(Kind kind, UUID player, long sub, long nowMillis, Runnable again) {
        Clocks own = clocks.computeIfAbsent(player, id -> new Clocks());
        Slot slot = new Slot(kind, sub);
        if (own.tryAcquire(slot, nowMillis)) return true;
        if (own.hold(slot, again)) {
            retry(own, slot, TimeUnit.MILLISECONDS.toNanos(own.untilInterval(slot, nowMillis) + 1));
        }
        return false;
    }

    // A request over its budget waits instead: the newest replaces any held one and is tried again a refill later.
    static boolean takeOrHoldLatest(ClientBudget budget, UUID player, long nowNanos, Runnable again) {
        if (budget.take(player, nowNanos)) return true;
        Clocks own = clocks.computeIfAbsent(player, id -> new Clocks());
        Slot slot = new Slot(budget, 0);
        if (own.hold(slot, again)) retry(own, slot, budget.refillNanos());
        return false;
    }

    private static void retry(Clocks own, Slot slot, long delayNanos) {
        Runnable release = () -> {
            Runnable held = own.release(slot);
            if (held != null) held.run();
        };
        RETRY.use(timer -> timer.schedule(release, delayNanos, TimeUnit.NANOSECONDS));
    }

    static void forget(UUID player) {
        Clocks own = clocks.remove(player);
        if (own != null) own.dropHeld();
    }
}
