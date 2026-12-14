package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.ArtworkDiskCache;
import com.nachtraben.soundstage.core.ArtworkLimit;
import com.nachtraben.soundstage.core.ArtworkResolver;
import com.nachtraben.soundstage.core.RelayedArtwork;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.nachtraben.soundstage.Lifetimes;
import com.nachtraben.soundstage.network.ArtworkRequestC2SPacket;
import com.nachtraben.soundstage.network.ArtworkS2CPacket;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ArtworkRelay {

    public static final String DIRECTORY = "soundstage-cache";
    public static final String ARTWORK_DIRECTORY = "artwork";

    static final int MAX_SOURCES = 8192;
    static final int MAX_OFFERED_PER_PLAYER = 2048;
    static final long MAX_CACHED_BYTES = 128L * 1024 * 1024;
    static final int MAX_CACHED_ENTRIES = 4096;
    static final int TIMEOUT_SECONDS = 10;

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    record Source(URI url, String trustedHost, AddonFetch fetch) {
        Source {
            fetch = fetch == null ? AddonFetch.NONE : fetch;
        }

        Source(URI url, String trustedHost) {
            this(url, trustedHost, AddonFetch.NONE);
        }
    }

    private static final Map<String, Source> SOURCES = Collections.synchronizedMap(lru(MAX_SOURCES));
    private static final Set<String> PUBLIC = Collections.newSetFromMap(Collections.synchronizedMap(lru(MAX_SOURCES)));
    private static final Map<UUID, Set<String>> OFFERED = new ConcurrentHashMap<>();
    private static final ArtworkLimit LIMIT = new ArtworkLimit();
    private static volatile ArtworkDiskCache disk;

    // Four at once: a media server answered 49 posters in 0.44 s four at a time and in 0.99 s two at a time.
    private static final LifetimeExecutor<ThreadPoolExecutor> FETCHERS = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Artwork", ArtworkRelay::fetchers);
    private static final LifetimeExecutor<ScheduledExecutorService> TIMER = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Artwork-Timer", LifetimeExecutor::scheduled);

    private static final ArtworkResolver RESOLVER = new ArtworkResolver(() -> disk, FETCHERS,
            System::currentTimeMillis, MAX_CACHED_BYTES, MAX_CACHED_ENTRIES);

    private ArtworkRelay() {}

    private static ThreadPoolExecutor fetchers(String name) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(512),
                DaemonThreads.factory(name));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    public static void serverStarting(Path serverDirectory) {
        Path folder = serverDirectory.resolve(DIRECTORY).resolve(ARTWORK_DIRECTORY).toAbsolutePath().normalize();
        ArtworkDiskCache made = new ArtworkDiskCache(folder, ArtworkDiskCache.DEFAULT_MAX_BYTES);
        int removed = made.start();
        if (removed > 0) {
            LOGGER.info("Removed {} unfinished artwork cache {} from {}.", removed,
                    removed == 1 ? "file" : "files", folder);
        }
        disk = made;
    }

    public static void serverStopped() {
        disk = null;
    }

    private static <K, V> LinkedHashMap<K, V> lru(int max) {
        return new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > max;
            }
        };
    }

    private static String register(String url, String trustedHost, AddonFetch fetch) {
        URI uri = AddonSourceManager.fetchable(url);
        if (uri == null) return "";
        String token = RelayedArtwork.token(uri.toString());
        String host = trustedHost == null ? "" : trustedHost.strip().toLowerCase(Locale.ROOT);
        SOURCES.put(token, new Source(uri, host, fetch));
        return token;
    }

    static String publicKey(String url, String trustedHost, AddonFetch fetch) {
        String token = register(url, trustedHost, fetch);
        if (token.isEmpty()) return "";
        PUBLIC.add(token);
        return RelayedArtwork.key(token, true);
    }

    public static String offer(UUID player, String url, String trustedHost) {
        return offer(player, url, trustedHost, AddonFetch.NONE);
    }

    static String offer(UUID player, String url, String trustedHost, AddonFetch fetch) {
        String token = register(url, trustedHost, fetch);
        if (token.isEmpty()) return "";
        Set<String> offered = OFFERED.computeIfAbsent(player,
                id -> Collections.newSetFromMap(Collections.synchronizedMap(lru(MAX_OFFERED_PER_PLAYER))));
        offered.add(token);
        return token;
    }

    public static void forget(UUID player) {
        OFFERED.remove(player);
        LIMIT.forget(player);
    }

    static boolean permitted(UUID player, String token) {
        if (PUBLIC.contains(token)) return true;
        Set<String> offered = OFFERED.get(player);
        return offered != null && offered.contains(token);
    }

    public static void handle(ServerPlayer player, ArtworkRequestC2SPacket packet) {
        String token = packet.token;
        if (!RelayedArtwork.isToken(token)) return;
        UUID id = player.getUUID();
        ArtworkLimit.Answer answer = LIMIT.admit(id, System.nanoTime() / 1_000_000L);
        if (answer == ArtworkLimit.Answer.IGNORED) return;
        if (answer == ArtworkLimit.Answer.LATER) {
            Network.sendToPlayer(player, ArtworkS2CPacket.later(token, packet.large));
            return;
        }
        // Not offered (yet) answers like no picture, so the client retries instead of waiting forever.
        Source source = permitted(id, token) ? SOURCES.get(token) : null;
        MinecraftServer server = Players.level(player).getServer();
        if (source == null || server == null) {
            Network.sendToPlayer(player, new ArtworkS2CPacket(token, packet.large, null));
            return;
        }
        boolean large = packet.large;
        sizes(token, source).whenComplete((sizes, error) -> server.execute(() -> {
            if (player.hasDisconnected()) return;
            byte[] png = sizes == null ? null : large ? sizes.large() : sizes.small();
            Network.sendToPlayer(player, new ArtworkS2CPacket(token, large, png));
        }));
    }

    static CompletableFuture<RelayedArtwork.Sizes> sizes(String token, Source source) {
        return RESOLVER.get(token, (etag, modified) -> fetch(source, etag, modified));
    }

    // The library's own host, as its add-on names it, against the host the artwork's address connects to (Link).
    static boolean trusts(URI url, String trustedHost) {
        if (trustedHost == null || trustedHost.isEmpty() || url == null) return false;
        boolean literal = !trustedHost.startsWith("[") && trustedHost.indexOf(':') >= 0;
        String bare = literal ? "[" + trustedHost + "]" : trustedHost;
        Link trusted = Link.parse("http://" + bare + "/");
        Link fetched = Link.parse(url.toString());
        return trusted != null && fetched != null && trusted.host().equals(fetched.host());
    }

    static ArtworkResolver.Fetched fetch(Source source, String etag, String modified) throws IOException {
        URI url = source.url();
        boolean trusted = trusts(url, source.trustedHost());
        WebMediaSourceManager web = AddonWebSources.forOrigin(url, source.fetch(), trusted);
        WebMediaFetch.Body body;
        try {
            body = web.reader(url).open(0, -1, etag, modified);
        } catch (WebMediaFetch.NotModified unchanged) {
            throw new ArtworkResolver.NotModified();
        }
        WebMediaFetch.Validators validators = body.validators();
        Runnable close = body::close;
        var deadline = TIMER.use(timer -> timer.schedule(close, TIMEOUT_SECONDS, TimeUnit.SECONDS));
        try (InputStream in = body.stream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) >= 0; ) {
                if (out.size() + n > RelayedArtwork.MAX_SOURCE_BYTES) {
                    throw new IOException("it is larger than " + RelayedArtwork.MAX_SOURCE_BYTES + " bytes");
                }
                out.write(buffer, 0, n);
            }
            RelayedArtwork.Sizes sizes = RelayedArtwork.shrink(out.toByteArray());
            return new ArtworkResolver.Fetched(sizes, validators == null ? null : validators.etag(),
                    validators == null ? null : validators.lastModified());
        } finally {
            deadline.cancel(false);
            body.close();
        }
    }
}
