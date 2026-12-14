package com.nachtraben.soundstage.core.video;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

// One track's subtitles, extracted once for every viewer who wants them, whatever each one chooses.
public final class SubtitleShares {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public interface Extractor {
        void extract(String key, CueSink deliver, BooleanSupplier wanted);
    }

    public static final int KEPT = 8;
    // A reader follows its film and mostly sleeps, so every track kept may have one running.
    public static final int RUNNING = KEPT;
    public static final long GRACE_NANOS = 30_000_000_000L;
    // A source that limits requests by address refuses the whole server once a client makes one fetch in a loop.
    public static final int STARTS_PER_MINUTE = 12;
    // One viewer stepping through tracks alone may start only a few of them a minute, whatever the others do.
    public static final int VIEWER_STARTS_PER_MINUTE = 4;
    // A share whose extraction ended early on an error that may pass starts again at most this often while wanted.
    public static final long RESTART_NANOS = 20_000_000_000L;
    static final long MINUTE_NANOS = 60_000_000_000L;
    // What one track and one film's tracks may hold; the server's whole limit is the budget's.
    public static final long TRACK_BYTES = 8L * 1024 * 1024;
    public static final long FILM_BYTES = 32L * 1024 * 1024;
    // A viewer stepping through a film's tracks keeps at most this many readers alive, the one they want included.
    public static final int PER_VIEWER = 2;

    private static final AtomicInteger IDS = new AtomicInteger();

    private enum State { WAITING, RUNNING, DONE }

    public static final class Share {
        private final String key;
        private final int id = IDS.incrementAndGet();
        private volatile CueTrack cues = CueTrack.EMPTY;
        private long cueBytes;
        private long delivered;
        // File blocks and sample tables; until the extraction first says what it holds, the room its start took.
        private long readerBytes;
        private boolean reserved;
        private Object claimedBy;
        private State state = State.WAITING;
        private long lastWanted;
        private Object owner;
        private boolean cancelled;
        private boolean endedEarly;
        private long restartAt;

        private Share(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public int id() {
            return id;
        }

        public CueTrack cues() {
            return cues;
        }
    }

    private final Extractor extractor;
    private final Executor pool;
    private final SubtitleBudget budget;
    private final Consumer<CueTrack> delivered;
    private final Map<String, Share> shares = new LinkedHashMap<>();
    private final ArrayDeque<Long> startedAt = new ArrayDeque<>();
    private final Map<Object, ArrayDeque<Long>> viewerStartedAt = new HashMap<>();
    private Set<String> wanted = Set.of();
    private Map<String, Object> owners = Map.of();
    private long filmBytes;
    private int running;
    private int started;
    private boolean closed;

    public SubtitleShares(Extractor extractor, Executor pool, SubtitleBudget budget) {
        this(extractor, pool, budget, cues -> {});
    }

    // delivered hears each track a reader hands over, for a sink that takes cues as they come.
    public SubtitleShares(Extractor extractor, Executor pool, SubtitleBudget budget, Consumer<CueTrack> delivered) {
        this.delivered = delivered;
        this.extractor = extractor;
        this.pool = pool;
        this.budget = budget;
    }

    // Each viewer's key; a key only one viewer wants counts against that viewer's limit once they move on.
    public synchronized void wantBy(Map<?, String> keyByViewer) {
        Map<String, Object> byKey = new HashMap<>();
        for (Map.Entry<?, String> entry : keyByViewer.entrySet()) {
            if (entry.getValue() != null) byKey.merge(entry.getValue(), entry.getKey(), (a, b) -> SHARED);
        }
        owners = byKey;
        add(keyByViewer.values());
    }

    private static final Object SHARED = new Object();

    private void add(Collection<String> keys) {
        Set<String> now = new HashSet<>();
        for (String key : keys) {
            if (key == null) continue;
            now.add(key);
            if (!closed) shares.computeIfAbsent(key, Share::new);
        }
        wanted = now;
    }

    // A new source took over the track: shares of keys it still reads the same way go on, the rest stop, and start
    // again from the new source when a viewer wants them.
    public synchronized void sourceChanged(Predicate<String> lasts) {
        Iterator<Share> it = shares.values().iterator();
        while (it.hasNext()) {
            Share share = it.next();
            if (lasts.test(share.key)) continue;
            drop(share);
            it.remove();
        }
    }

    public synchronized void settle(long nowNanos) {
        if (closed) return;
        Iterator<Share> it = shares.values().iterator();
        while (it.hasNext()) {
            Share share = it.next();
            if (wanted.contains(share.key)) {
                share.lastWanted = nowNanos;
                share.owner = owners.get(share.key);
                restartIfDue(share, nowNanos);
                continue;
            }
            if (share.state == State.WAITING) {
                it.remove();
            } else if (share.state == State.RUNNING && nowNanos - share.lastWanted > GRACE_NANOS) {
                drop(share);
                it.remove();
            }
        }
        limitViewers();
        boolean freed = true;
        while (freed && budget.full()) freed = dropOldestUnwanted();
        for (Share share : new ArrayList<>(shares.values())) {
            if (share.state != State.WAITING) continue;
            if (running >= RUNNING) break;
            if (holding() >= KEPT && !dropOldestUnwanted()) break;
            if (budget.full()) break;
            if (inLastMinute(startedAt, nowNanos) >= STARTS_PER_MINUTE) break;
            ArrayDeque<Long> viewer = viewerStarts(share, nowNanos);
            if (viewer != null && viewer.size() >= VIEWER_STARTS_PER_MINUTE) continue;
            if (!start(share)) continue;
            startedAt.addLast(nowNanos);
            if (viewer != null) viewer.addLast(nowNanos);
        }
    }

    // A wanted share whose extraction ended early waits, then starts again as any waiting share does.
    private void restartIfDue(Share share, long nowNanos) {
        if (share.state != State.DONE || !share.endedEarly) return;
        if (share.restartAt == 0) share.restartAt = nowNanos + RESTART_NANOS;
        if (nowNanos - share.restartAt < 0) return;
        share.endedEarly = false;
        share.restartAt = 0;
        share.state = State.WAITING;
    }

    // The starts of the one viewer a share is for this past minute; null for a share several viewers want.
    private ArrayDeque<Long> viewerStarts(Share share, long nowNanos) {
        viewerStartedAt.values().removeIf(times -> inLastMinute(times, nowNanos) == 0);
        if (share.owner == null || share.owner == SHARED) return null;
        return viewerStartedAt.computeIfAbsent(share.owner, unused -> new ArrayDeque<>());
    }

    // Starts count for a whole minute after they happen, not a minute's average, so a burst can never exceed the limit.
    private static int inLastMinute(ArrayDeque<Long> times, long nowNanos) {
        while (!times.isEmpty() && nowNanos - times.peekFirst() >= MINUTE_NANOS) times.pollFirst();
        return times.size();
    }

    // A viewer's own tracks beyond the limit stop now instead of after their grace, the least recently wanted first.
    private void limitViewers() {
        Map<Object, List<Share>> byOwner = new HashMap<>();
        for (Share share : shares.values()) {
            if (share.state == State.DONE || share.owner == null || share.owner == SHARED) continue;
            byOwner.computeIfAbsent(share.owner, unused -> new ArrayList<>()).add(share);
        }
        for (List<Share> own : byOwner.values()) {
            own.sort(Comparator.comparingLong((Share s) -> wanted.contains(s.key) ? Long.MAX_VALUE : s.lastWanted));
            for (int i = 0; i < own.size() - PER_VIEWER; i++) {
                drop(own.get(i));
                shares.remove(own.get(i).key);
            }
        }
    }

    private boolean dropOldestUnwanted() {
        Share oldest = null;
        for (Share share : shares.values()) {
            if (share.state != State.DONE || wanted.contains(share.key)) continue;
            if (oldest == null || share.lastWanted < oldest.lastWanted) oldest = share;
        }
        if (oldest == null) return false;
        drop(oldest);
        shares.remove(oldest.key);
        return true;
    }

    public synchronized Share share(String key) {
        return key == null ? null : shares.get(key);
    }

    public synchronized int started() {
        return started;
    }

    public synchronized List<String> keys() {
        return List.copyOf(shares.keySet());
    }

    public synchronized void close() {
        closed = true;
        for (Share share : shares.values()) drop(share);
        shares.clear();
    }

    private int holding() {
        int holding = 0;
        for (Share share : shares.values()) {
            if (share.state != State.WAITING) holding++;
        }
        return holding;
    }

    // A start the server's readers, the viewer's own share or the pool cannot take waits, and uses none of the minute's
    // starts.
    private boolean start(Share share) {
        Object viewer = share.owner == SHARED ? null : share.owner;
        if (!budget.claim(viewer)) return false;
        share.state = State.RUNNING;
        share.claimedBy = viewer;
        share.reserved = true;
        account(share, 0, share.delivered, budget.startBytes());
        running++;
        started++;
        try {
            pool.execute(() -> run(share));
            return true;
        } catch (RejectedExecutionException e) {
            share.state = State.WAITING;
            running--;
            started--;
            budget.release(viewer);
            share.reserved = false;
            account(share, 0, 0, 0);
            return false;
        }
    }

    private void run(Share share) {
        try {
            extractor.extract(share.key, new CueSink() {
                @Override
                public void accept(CueTrack cues) {
                    deliver(share, cues);
                }

                @Override
                public boolean room(long cueBytes, long readerBytes) {
                    return reserve(share, cueBytes, readerBytes);
                }

                @Override
                public void endedEarly() {
                    markEndedEarly(share);
                }
            }, () -> stillWanted(share));
        } catch (RuntimeException e) {
            LOGGER.warn("A film's subtitles could not be read", e);
        } finally {
            synchronized (this) {
                running--;
                budget.release(share.claimedBy);
                share.reserved = false;
                if (!share.cancelled) account(share, share.cueBytes, share.delivered, 0);
                if (share.state == State.RUNNING) share.state = State.DONE;
            }
        }
    }

    private synchronized void markEndedEarly(Share share) {
        if (!closed && !share.cancelled) share.endedEarly = true;
    }

    private synchronized boolean stillWanted(Share share) {
        return !closed && !share.cancelled;
    }

    private synchronized void deliver(Share share, CueTrack cues) {
        if (closed || share.cancelled || cues == null) return;
        account(share, share.cueBytes, SubtitleBudget.bytesOf(cues), share.reserved ? 0 : share.readerBytes);
        share.reserved = false;
        share.cues = cues;
        delivered.accept(cues);
    }

    // What a reader holds is counted as it is; it may read on while that fits its track, its film and the server.
    private synchronized boolean reserve(Share share, long cueBytes, long readerBytes) {
        if (closed || share.cancelled) return false;
        share.reserved = false;
        account(share, cueBytes, share.delivered, readerBytes);
        return cueBytes <= TRACK_BYTES && filmBytes <= FILM_BYTES && budget.held() <= budget.limit();
    }

    private static long cuePart(Share share) {
        return Math.max(share.cueBytes, share.delivered);
    }

    private void account(Share share, long cueBytes, long delivered, long readerBytes) {
        long cueBefore = cuePart(share);
        long before = cueBefore + share.readerBytes;
        share.cueBytes = cueBytes;
        share.delivered = delivered;
        share.readerBytes = readerBytes;
        filmBytes += cuePart(share) - cueBefore;
        budget.add(cuePart(share) + readerBytes - before);
    }

    public synchronized long filmBytes() {
        return filmBytes;
    }

    private void drop(Share share) {
        share.cancelled = true;
        account(share, 0, 0, 0);
    }
}
