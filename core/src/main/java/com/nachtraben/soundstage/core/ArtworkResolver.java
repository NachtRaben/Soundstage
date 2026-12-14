package com.nachtraben.soundstage.core;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class ArtworkResolver {

    public static final long RETRY_MILLIS = 10L * 60 * 1000;
    public static final long RECHECK_MILLIS = 7L * 24 * 60 * 60 * 1000;

    private static final RelayedArtwork.Sizes NONE = new RelayedArtwork.Sizes(new byte[0], new byte[0]);

    public record Fetched(RelayedArtwork.Sizes sizes, String etag, String lastModified) {}

    @FunctionalInterface
    public interface Fetch {
        Fetched get(String etag, String lastModified) throws IOException;
    }

    public static final class NotModified extends IOException {
        public NotModified() {
            super("the source has not changed");
        }
    }

    private record Entry(RelayedArtwork.Sizes sizes, long checkedAt, String etag, String lastModified) {
        boolean failed() {
            return sizes.bytes() == 0;
        }
    }

    private final Supplier<ArtworkDiskCache> disk;
    private final Executor executor;
    private final LongSupplier clock;
    private final long maxBytes;
    private final int maxEntries;
    private final Map<String, CompletableFuture<RelayedArtwork.Sizes>> fetching = new ConcurrentHashMap<>();
    private final Set<String> refreshing = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<String, Entry> cache = new LinkedHashMap<>(64, 0.75f, true);
    private long cachedBytes = 0;

    public ArtworkResolver(Supplier<ArtworkDiskCache> disk, Executor executor, LongSupplier clock, long maxBytes,
                           int maxEntries) {
        this.disk = disk;
        this.executor = executor;
        this.clock = clock;
        this.maxBytes = maxBytes;
        this.maxEntries = maxEntries;
    }

    public CompletableFuture<RelayedArtwork.Sizes> get(String token, Fetch fetch) {
        long now = clock.getAsLong();
        Entry entry;
        synchronized (cache) {
            entry = cache.get(token);
            if (entry != null && entry.failed() && now - entry.checkedAt() >= RETRY_MILLIS) {
                drop(token);
                entry = null;
            }
        }
        if (entry != null) {
            if (entry.failed()) return CompletableFuture.completedFuture(null);
            if (now - entry.checkedAt() >= RECHECK_MILLIS) refresh(token, entry, fetch);
            return CompletableFuture.completedFuture(entry.sizes());
        }
        // Made outside the map: a refused submit takes its own future out again, which no map call may do from within.
        CompletableFuture<RelayedArtwork.Sizes> future = new CompletableFuture<>();
        CompletableFuture<RelayedArtwork.Sizes> running = fetching.putIfAbsent(token, future);
        if (running != null) return running;
        try {
            executor.execute(() -> {
                RelayedArtwork.Sizes result = null;
                try {
                    result = load(token, fetch);
                } finally {
                    fetching.remove(token, future);
                    future.complete(result);
                }
            });
        } catch (RuntimeException rejected) {
            fetching.remove(token, future);
            future.complete(null);
        }
        return future;
    }

    private RelayedArtwork.Sizes load(String token, Fetch fetch) {
        ArtworkDiskCache kept = disk.get();
        long now = clock.getAsLong();
        if (kept != null) {
            RelayedArtwork.Sizes stored = kept.load(token);
            if (stored != null) {
                ArtworkDiskCache.Meta meta = kept.meta(token);
                if (meta == null) {
                    meta = new ArtworkDiskCache.Meta(now, null, null);
                    kept.storeMeta(token, meta);
                }
                Entry entry = new Entry(stored, meta.checkedAt(), meta.etag(), meta.lastModified());
                remember(token, entry);
                if (now - entry.checkedAt() >= RECHECK_MILLIS) refresh(token, entry, fetch);
                return stored;
            }
        }
        try {
            Fetched fetched = fetch.get(null, null);
            store(token, fetched, now);
            return fetched.sizes();
        } catch (IOException | RuntimeException e) {
            remember(token, new Entry(NONE, now, null, null));
            return null;
        }
    }

    private void refresh(String token, Entry old, Fetch fetch) {
        if (!refreshing.add(token)) return;
        try {
            executor.execute(() -> {
                long now = clock.getAsLong();
                try {
                    Fetched fetched = fetch.get(old.etag(), old.lastModified());
                    store(token, fetched, now);
                } catch (NotModified unchanged) {
                    remember(token, new Entry(old.sizes(), now, old.etag(), old.lastModified()));
                    ArtworkDiskCache kept = disk.get();
                    if (kept != null) {
                        kept.storeMeta(token, new ArtworkDiskCache.Meta(now, old.etag(), old.lastModified()));
                    }
                } catch (IOException | RuntimeException e) {
                    remember(token, new Entry(old.sizes(), now - RECHECK_MILLIS + RETRY_MILLIS, old.etag(),
                            old.lastModified()));
                } finally {
                    refreshing.remove(token);
                }
            });
        } catch (RuntimeException rejected) {
            refreshing.remove(token);
        }
    }

    private void store(String token, Fetched fetched, long now) {
        ArtworkDiskCache kept = disk.get();
        if (kept != null && kept.store(token, fetched.sizes())) {
            kept.storeMeta(token, new ArtworkDiskCache.Meta(now, fetched.etag(), fetched.lastModified()));
        }
        remember(token, new Entry(fetched.sizes(), now, fetched.etag(), fetched.lastModified()));
    }

    private void drop(String token) {
        Entry old = cache.remove(token);
        if (old != null) cachedBytes -= old.sizes().bytes();
    }

    private void remember(String token, Entry entry) {
        synchronized (cache) {
            drop(token);
            cache.put(token, entry);
            cachedBytes += entry.sizes().bytes();
            Iterator<Map.Entry<String, Entry>> eldest = cache.entrySet().iterator();
            while ((cachedBytes > maxBytes || cache.size() > maxEntries) && eldest.hasNext()) {
                Map.Entry<String, Entry> victim = eldest.next();
                if (victim.getKey().equals(token)) continue;
                cachedBytes -= victim.getValue().sizes().bytes();
                eldest.remove();
            }
        }
    }
}
