package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.RateMeter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongSupplier;

public final class VideoRelayState<V> {

    public static final long LOOKAHEAD_MILLIS = 600;

    public static final long CLOCK_INTERVAL_NANOS = 500_000_000L;

    public static final long MAX_QUEUED_MILLIS = 20_000;

    static final int MAX_QUEUED_UNITS = 1800;
    // 96 MiB holds the five and a half seconds a picture runs ahead of playback at 4K Blu-ray's top rate, 128 Mbit/s.
    static final long MAX_QUEUED_BYTES = 96L * 1024 * 1024;

    // Every relay's queue and kept pictures together, so sixteen receivers passing films on cannot hold gigabytes.
    public static final long MAX_SERVER_HELD_BYTES = 256L * 1024 * 1024;
    private static final HeldBytes SERVER_HELD = new HeldBytes(MAX_SERVER_HELD_BYTES);

    // What a picture may cost to send: the server's cap and the viewer's own connection decide, per viewer. A kept
    // viewer's picture goes only with room to spare, as it is the first given up.
    public interface Gate<V> {
        Gate<Object> OPEN = new Gate<>() {
            @Override
            public boolean send(Object viewer, int bytes, long nowNanos, boolean kept) {
                return true;
            }

            @Override
            public boolean replay(Object viewer, long bytes, long nowNanos) {
                return true;
            }

            @Override
            public boolean decodes(Object viewer) {
                return true;
            }
        };

        boolean send(V viewer, int bytes, long nowNanos, boolean kept);

        // Whether this viewer's game can show the picture being sent; one that cannot is sent none of it.
        boolean decodes(V viewer);

        boolean replay(V viewer, long bytes, long nowNanos);
    }

    private static final byte[] NONE = new byte[0];

    private static final AtomicInteger GENERATIONS = new AtomicInteger();

    public enum Kind { START, FRAME, CLOCK, STOP }

    public record Send<P>(Kind kind, int generation, long millis, boolean flag, byte[] data, List<P> to) {}

    public enum Accepted {
        QUEUED,
        IGNORED,
        TOO_LARGE
    }

    private final int maxUnitBytes;
    private final BooleanSupplier paused;
    private final Function<? super V, UUID> idOf;

    private Object attached;
    private LongSupplier position;
    private Run run;
    private final List<Send<V>> pendingStops = new ArrayList<>();
    private boolean closed;
    private long tooLarge;
    private int firstTooLargeBytes;
    private long shed;
    private final PictureWatchers watchers;
    private Gate<? super V> gate = Gate.OPEN;
    private final HeldBytes.Part held;
    private final RateMeter liveRate = new RateMeter();

    public VideoRelayState(int maxUnitBytes, BooleanSupplier paused, Function<? super V, UUID> idOf) {
        this(maxUnitBytes, paused, idOf, SERVER_HELD);
    }

    VideoRelayState(int maxUnitBytes, BooleanSupplier paused, Function<? super V, UUID> idOf, HeldBytes server) {
        this.maxUnitBytes = maxUnitBytes;
        this.paused = paused;
        this.idOf = idOf;
        this.held = server.part();
        this.watchers = new PictureWatchers(held);
    }

    public synchronized void gate(Gate<? super V> gate) {
        this.gate = gate == null ? Gate.OPEN : gate;
    }

    // What one viewer is sent of the live pictures a second, as the relay last measured it.
    public synchronized long liveBytesPerSecond() {
        return liveRate.perSecond();
    }

    public synchronized boolean watch(UUID player, Watching state, long nowNanos) {
        if (closed) return false;
        return watchers.request(player, state, nowNanos);
    }

    // Whether this player decides the picture's form and shares the bandwidth: looking, without a break, long enough.
    public synchronized boolean counted(UUID player, long nowNanos) {
        return watchers.counted(player, nowNanos);
    }

    public synchronized boolean unwatched(long nowNanos) {
        return watchers.unwatched(nowNanos);
    }

    public synchronized boolean anyCounted(long nowNanos) {
        return watchers.anyCounted(nowNanos);
    }

    // The generation the viewers were last told of, or -1 when no picture is being sent.
    public synchronized int generation() {
        return run == null ? -1 : run.generation;
    }

    public synchronized void forgetWatcher(UUID player, long nowNanos) {
        watchers.forget(player, nowNanos);
    }

    public synchronized void attach(Object track, LongSupplier position) {
        if (closed) return;
        closeRun();
        attached = track;
        this.position = position;
    }

    public synchronized void detach(Object track, boolean reclaimed) {
        if (closed || track != attached) return;
        attached = null;
        position = null;
        if (run == null) return;
        if (reclaimed && !run.voided) {
            run.frozen = true;
            run.finished = false;
            clearQueue(run);
        } else {
            closeRun();
        }
    }

    public synchronized void seeking(Object track) {
        if (closed || track != attached || run == null) return;
        run.voided = true;
        clearQueue(run);
        watchers.dropPictures();
    }

    public synchronized void abandon(Object track) {
        if (closed || track != attached) return;
        closeRun();
    }

    public synchronized void endPicture() {
        if (closed) return;
        attached = null;
        position = null;
        closeRun();
    }

    public synchronized void begin(Object track, int trackGeneration, long startMillis) {
        if (closed || track != attached) return;
        if (run != null) clearQueue(run);
        run = new Run(trackGeneration, startMillis, paused.getAsBoolean());
        watchers.dropPictures();
    }

    public synchronized Accepted accept(Object track, int trackGeneration, long ptsMillis, boolean keyframe,
                                        byte[] data) {
        Run current = run;
        if (closed || track != attached || current == null || current.trackGeneration != trackGeneration
                || current.voided || current.finished) {
            return Accepted.IGNORED;
        }
        if (data.length > maxUnitBytes) {
            if (tooLarge++ == 0) firstTooLargeBytes = data.length;
            current.gapPending = true;
            return Accepted.TOO_LARGE;
        }
        current.queue.addLast(new Unit(ptsMillis, keyframe, data, current.gapPending));
        current.gapPending = false;
        current.queuedBytes += data.length;
        held.add(data.length);
        while (current.overBound()) shedOldestGroup(current);
        return Accepted.QUEUED;
    }

    public synchronized void end(Object track, int trackGeneration) {
        Run current = run;
        if (closed || track != attached || current == null || current.trackGeneration != trackGeneration
                || current.voided) {
            return;
        }
        current.finished = true;
    }

    public synchronized boolean wantsAudience() {
        return !closed && run != null;
    }

    public synchronized void poll(long nowNanos, Collection<? extends V> audience, List<Send<V>> out) {
        out.addAll(pendingStops);
        pendingStops.clear();
        watchers.sweep(nowNanos);
        Run current = run;
        if (closed || current == null) return;
        if (!current.voided && !current.frozen) {
            current.position = position.getAsLong();
        }

        current.viewers.keySet().retainAll(audience);
        List<V> arrivals = new ArrayList<>();
        for (V viewer : audience) {
            if (!current.viewers.containsKey(viewer)) {
                current.viewers.put(viewer, new Viewer());
                arrivals.add(viewer);
            }
        }
        if (!arrivals.isEmpty()) {
            out.add(new Send<>(Kind.START, current.generation, 0L, false, NONE, arrivals));
            current.clockDue = true;
        }
        if (current.voided) return;

        startWatchers(current, nowNanos, out);
        sendDuePictures(current, nowNanos, out);
        watchers.keepFrom(current.position);
        liveRate.measure(nowNanos);

        boolean isPaused = paused.getAsBoolean();
        if (isPaused != current.wasPaused) {
            current.wasPaused = isPaused;
            current.clockDue = true;
        }
        if (current.clockDue || nowNanos - current.nextClockNanos >= 0) {
            current.clockDue = false;
            current.nextClockNanos = nowNanos + CLOCK_INTERVAL_NANOS;
            if (!current.viewers.isEmpty()) {
                out.add(new Send<>(Kind.CLOCK, current.generation, current.position, isPaused, NONE,
                        viewersOf(current)));
            }
        }

        if (current.finished && current.queue.isEmpty() && current.position >= current.lastSentMillis) {
            stop(current, out);
            run = null;
            watchers.dropPictures();
        }
    }

    public synchronized void close(List<Send<V>> out) {
        if (closed) return;
        closeRun();
        out.addAll(pendingStops);
        pendingStops.clear();
        closed = true;
        attached = null;
        position = null;
        watchers.clear();
    }

    public synchronized long queuedBytes() {
        Run current = run;
        return current == null ? 0 : current.queuedBytes;
    }

    public synchronized long tooLargeUnits() {
        return tooLarge;
    }

    public synchronized int firstTooLargeBytes() {
        return firstTooLargeBytes;
    }

    public synchronized long shedUnits() {
        return shed;
    }

    // A new watcher, and one back from a keep whose pictures were cut, start from the kept group.
    private void startWatchers(Run current, long nowNanos, List<Send<V>> out) {
        List<V> starting = null;
        for (Map.Entry<V, Viewer> entry : current.viewers.entrySet()) {
            Viewer viewer = entry.getValue();
            UUID id = idOf.apply(entry.getKey());
            boolean watching = watchers.watching(id);
            boolean kept = watching && watchers.kept(id);
            boolean returned = viewer.kept && watching && !kept && viewer.awaitingKeyframe;
            viewer.kept = kept;
            if (watching == viewer.watching && !returned) continue;
            viewer.watching = watching;
            viewer.awaitingKeyframe = true;
            if (watching) {
                if (starting == null) starting = new ArrayList<>();
                starting.add(entry.getKey());
            }
        }
        if (starting == null) return;
        List<KeptGroup.Picture> kept = watchers.pictures();
        if (kept.isEmpty()) return;
        long keptBytes = 0;
        for (KeptGroup.Picture picture : kept) keptBytes += picture.data().length;
        List<V> to = new ArrayList<>(starting.size());
        long liveBytesPerSecond = liveRate.perSecond();
        for (V viewer : starting) {
            if (gate.decodes(viewer) && watchers.mayReplay(idOf.apply(viewer), keptBytes, nowNanos, liveBytesPerSecond)
                    && gate.replay(viewer, keptBytes, nowNanos)) {
                to.add(viewer);
            }
        }
        if (to.isEmpty()) return;
        for (KeptGroup.Picture picture : kept) {
            out.add(new Send<>(Kind.FRAME, current.generation, picture.ptsMillis(), picture.keyframe(), picture.data(),
                    to));
        }
        for (V viewer : to) current.viewers.get(viewer).awaitingKeyframe = false;
    }

    private void sendDuePictures(Run current, long nowNanos, List<Send<V>> out) {
        long due = current.position + LOOKAHEAD_MILLIS;
        Unit unit;
        while ((unit = current.queue.peekFirst()) != null && unit.ptsMillis() <= due) {
            current.queue.pollFirst();
            current.queuedBytes -= unit.data().length;
            held.add(-unit.data().length);
            current.lastSentMillis = Math.max(current.lastSentMillis, unit.ptsMillis());
            watchers.sent(unit.ptsMillis(), unit.keyframe(), unit.afterGap(), unit.data());
            liveRate.add(unit.data().length);
            List<V> to = new ArrayList<>(current.viewers.size());
            for (Map.Entry<V, Viewer> entry : current.viewers.entrySet()) {
                Viewer viewer = entry.getValue();
                if (!viewer.watching) continue;
                boolean kept = watchers.kept(idOf.apply(entry.getKey()));
                if (unit.keyframe()) {
                    viewer.awaitingKeyframe = false;
                } else if (unit.afterGap()) {
                    viewer.awaitingKeyframe = true;
                }
                if (viewer.awaitingKeyframe) continue;
                // A picture held back leaves the viewer's decoder without it, so it waits for the next keyframe.
                if (!gate.send(entry.getKey(), unit.data().length, nowNanos, kept)) {
                    viewer.awaitingKeyframe = true;
                    continue;
                }
                to.add(entry.getKey());
            }
            if (!to.isEmpty()) {
                out.add(new Send<>(Kind.FRAME, current.generation, unit.ptsMillis(), unit.keyframe(), unit.data(), to));
            }
        }
    }

    private void shedOldestGroup(Run current) {
        do {
            Unit dropped = current.queue.pollFirst();
            current.queuedBytes -= dropped.data().length;
            held.add(-dropped.data().length);
            shed++;
        } while (!current.queue.isEmpty() && !current.queue.peekFirst().keyframe());
        if (current.queue.isEmpty()) current.gapPending = true;
    }

    private void clearQueue(Run current) {
        current.queue.clear();
        held.add(-current.queuedBytes);
        current.queuedBytes = 0;
    }

    private void closeRun() {
        if (run != null) {
            stop(run, pendingStops);
            clearQueue(run);
            run = null;
        }
        watchers.dropPictures();
    }

    private void stop(Run current, List<Send<V>> out) {
        if (!current.viewers.isEmpty()) {
            out.add(new Send<>(Kind.STOP, current.generation, 0L, false, NONE, viewersOf(current)));
        }
    }

    private List<V> viewersOf(Run current) {
        return new ArrayList<>(current.viewers.keySet());
    }

    private record Unit(long ptsMillis, boolean keyframe, byte[] data, boolean afterGap) {}

    private static final class Viewer {
        boolean watching;
        boolean kept;
        boolean awaitingKeyframe = true;
    }

    private final class Run {
        final int generation = GENERATIONS.incrementAndGet();
        final int trackGeneration;
        final ArrayDeque<Unit> queue = new ArrayDeque<>();
        long queuedBytes;
        final Map<V, Viewer> viewers = new LinkedHashMap<>();
        boolean finished;
        boolean voided;
        boolean frozen;
        boolean gapPending;
        long position;
        long lastSentMillis = Long.MIN_VALUE;
        boolean clockDue = true;
        long nextClockNanos;
        boolean wasPaused;

        Run(int trackGeneration, long startMillis, boolean paused) {
            this.trackGeneration = trackGeneration;
            this.position = startMillis;
            this.wasPaused = paused;
        }

        boolean overBound() {
            if (queue.size() > MAX_QUEUED_UNITS || queuedBytes > MAX_QUEUED_BYTES) return true;
            if (!queue.isEmpty() && held.overShare()) return true;
            return queue.size() > 1 && queue.peekLast().ptsMillis() - queue.peekFirst().ptsMillis() > MAX_QUEUED_MILLIS;
        }
    }
}
