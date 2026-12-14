package com.nachtraben.soundstage.core.video;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

// Whether one viewer's connection keeps up, judged from what waits for that viewer alone. Falling behind holds the
// picture costing that viewer most, then the next; nobody else's pictures, and nothing the server makes.
public final class ViewerLink<K> {

    // A backlog must last this long before a viewer is judged slow: a burst of chunks or a keyframe drains by itself.
    public static final long SLOW_HOLD_NANOS = 3_000_000_000L;
    public static final long FIRST_RETRY_NANOS = 10_000_000_000L;
    public static final long LONGEST_RETRY_NANOS = 120_000_000_000L;
    // A receiver that has kept up this long since it was last held starts its waits again from the first.
    public static final long FORGIVE_NANOS = 60_000_000_000L;
    public static final long BEHIND_FLOOR_BYTES = 1L << 20;
    public static final double BEHIND_SECONDS = 2.0;
    public static final long CAUGHT_UP_BYTES = 256L << 10;
    // A marker interval and a round trip: what a viewer that keeps up always has on the way.
    public static final double CAUGHT_UP_SECONDS = 0.5;
    // What a receiver costs this viewer is what it sent them over the last one to two of these.
    static final long COST_WINDOW_NANOS = 1_000_000_000L;

    private static final long NONE = Long.MIN_VALUE;

    private final Map<K, Receiver> receivers = new HashMap<>();
    private long behindSince = NONE;
    private long leastBehind;
    private long resumedAt = NONE;

    // The server's own line is blamed only when every player still sent pictures anywhere is behind, and there are at
    // least two: one player watching two receivers is one player. A player who looked away says nothing about it now.
    public static <P> boolean serverBehind(Collection<? extends Collection<P>> watchedByReceiver,
                                           Function<? super P, ? extends ViewerLink<?>> linkOf) {
        Set<P> players = new HashSet<>();
        for (Collection<P> watched : watchedByReceiver) players.addAll(watched);
        int slow = 0;
        for (P id : players) {
            ViewerLink<?> link = linkOf.apply(id);
            if (link == null) continue;
            if (!link.slow()) return false;
            slow++;
        }
        return slow >= 2;
    }

    // How much may wait for this viewer before it counts as behind, at the pictures' own rate.
    public static long behindBytes(long picturesBytesPerSecond) {
        return Math.max(BEHIND_FLOOR_BYTES, Math.round(Math.max(0, picturesBytesPerSecond) * BEHIND_SECONDS));
    }

    // How little must wait for a slow viewer before it is tried again, at the rate of everything it is sent.
    public static long caughtUpBytes(long picturesBytesPerSecond) {
        return Math.max(CAUGHT_UP_BYTES, Math.round(Math.max(0, picturesBytesPerSecond) * CAUGHT_UP_SECONDS));
    }

    public synchronized void sent(K receiver, long bytes, long nowNanos) {
        receiver(receiver).cost.add(bytes, nowNanos);
    }

    // Asked for each picture `receiver` would send this viewer: true when it may be sent now.
    public synchronized boolean maySend(K receiver, long waitingBytes, long picturesBytesPerSecond, long nowNanos) {
        Receiver asking = receiver(receiver);
        if (asking.held) return resume(asking, waitingBytes, picturesBytesPerSecond, nowNanos);
        if (asking.keptUpSince != NONE && nowNanos - asking.keptUpSince >= FORGIVE_NANOS) {
            asking.wait = FIRST_RETRY_NANOS;
        }
        if (!fallenBehind(waitingBytes, picturesBytesPerSecond, nowNanos)) return true;
        Receiver heaviest = heaviestPlaying(asking, nowNanos);
        heaviest.hold(nowNanos);
        behindSince = nowNanos;
        leastBehind = waitingBytes;
        return heaviest != asking;
    }

    // Behind for the whole hold without what waits ever falling: a backlog that drains is a viewer catching up.
    private boolean fallenBehind(long waitingBytes, long picturesBytesPerSecond, long nowNanos) {
        if (waitingBytes <= behindBytes(picturesBytesPerSecond)) {
            behindSince = NONE;
            return false;
        }
        if (behindSince == NONE || waitingBytes < leastBehind) {
            behindSince = nowNanos;
            leastBehind = waitingBytes;
            return false;
        }
        return nowNanos - behindSince >= SLOW_HOLD_NANOS;
    }

    private Receiver heaviestPlaying(Receiver asking, long nowNanos) {
        Receiver heaviest = asking;
        long most = asking.cost.bytes(nowNanos);
        for (Receiver other : receivers.values()) {
            if (other.held) continue;
            long cost = other.cost.bytes(nowNanos);
            if (cost > most) {
                heaviest = other;
                most = cost;
            }
        }
        return heaviest;
    }

    // One held receiver comes back at a time, the lightest whose wait is over, once what waits has drained.
    private boolean resume(Receiver asking, long waitingBytes, long picturesBytesPerSecond, long nowNanos) {
        if (nowNanos - asking.retryAt < 0 || waitingBytes > caughtUpBytes(picturesBytesPerSecond)) return false;
        if (resumedAt != NONE && nowNanos - resumedAt < SLOW_HOLD_NANOS) return false;
        Receiver lightest = asking;
        for (Receiver other : receivers.values()) {
            if (other.held && nowNanos - other.retryAt >= 0 && other.heldCost < lightest.heldCost) lightest = other;
        }
        lightest.resume(nowNanos);
        resumedAt = nowNanos;
        behindSince = NONE;
        return lightest == asking;
    }

    // Any of this viewer's pictures held for its connection.
    public synchronized boolean slow() {
        for (Receiver receiver : receivers.values()) {
            if (receiver.held) return true;
        }
        return false;
    }

    public synchronized boolean held(K receiver) {
        Receiver known = receivers.get(receiver);
        return known != null && known.held;
    }

    // A receiver held for this viewer is not replayed when it comes back; it waits for the next keyframe.
    public synchronized boolean mayReplay(K receiver, long nowNanos) {
        Receiver known = receivers.get(receiver);
        if (known == null) return true;
        if (known.held) return false;
        return known.resumedAt == NONE || nowNanos - known.resumedAt >= FORGIVE_NANOS;
    }

    public synchronized void forget(K receiver) {
        receivers.remove(receiver);
    }

    private Receiver receiver(K key) {
        Receiver known = receivers.get(key);
        if (known == null) {
            known = new Receiver();
            receivers.put(key, known);
        }
        return known;
    }

    private static final class Receiver {
        final RecentBytes cost = new RecentBytes();
        boolean held;
        long heldCost;
        long retryAt = NONE;
        long wait = FIRST_RETRY_NANOS;
        long keptUpSince = NONE;
        long resumedAt = NONE;

        void hold(long nowNanos) {
            held = true;
            heldCost = cost.bytes(nowNanos);
            retryAt = nowNanos + wait;
            wait = Math.min(LONGEST_RETRY_NANOS, wait * 2);
            keptUpSince = NONE;
        }

        void resume(long nowNanos) {
            held = false;
            keptUpSince = nowNanos;
            resumedAt = nowNanos;
        }
    }

    private static final class RecentBytes {
        private long windowStart = NONE;
        private long current;
        private long previous;

        void add(long bytes, long nowNanos) {
            roll(nowNanos);
            current += Math.max(0, bytes);
        }

        long bytes(long nowNanos) {
            roll(nowNanos);
            return previous + current;
        }

        private void roll(long nowNanos) {
            if (windowStart == NONE) {
                windowStart = nowNanos;
                return;
            }
            long windows = (nowNanos - windowStart) / COST_WINDOW_NANOS;
            if (windows <= 0) return;
            previous = windows == 1 ? current : 0;
            current = 0;
            windowStart += windows * COST_WINDOW_NANOS;
        }
    }
}
