package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.api.LibraryProvider;
import com.nachtraben.soundstage.api.LibraryStatus;
import com.nachtraben.soundstage.api.LiveAudio;
import com.nachtraben.soundstage.api.MediaResolver;
import com.nachtraben.soundstage.api.ReceiverPage;
import com.nachtraben.soundstage.api.ReceiverShare;
import com.nachtraben.soundstage.api.Registrar;
import com.nachtraben.soundstage.api.receiver.ActionGate;
import com.nachtraben.soundstage.api.receiver.AddonCommand;
import com.nachtraben.soundstage.api.receiver.ListenerMute;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.ReceiverListener;
import com.nachtraben.soundstage.api.receiver.Receivers;
import com.nachtraben.soundstage.api.receiver.StartGate;
import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.api.SettingsProvider;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.Resolved;
import com.nachtraben.soundstage.api.Side;
import com.nachtraben.soundstage.api.SoundstageAddon;
import com.nachtraben.soundstage.api.SoundstageApi;
import com.nachtraben.soundstage.api.VisualizerFactory;
import com.nachtraben.soundstage.Lifetimes;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.HashMap;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;

public final class Addons {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public static final long TIMEOUT_SECONDS = 10;
    public static final int MAX_LIBRARIES = 32;
    public static final int MAX_VISUALIZERS = 64;
    public static final int MAX_KEY = 66;

    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,32}");

    private static final LifetimeExecutor<ThreadPoolExecutor> EXECUTOR = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Addon", name -> {
                ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(256), DaemonThreads.factory(name));
                pool.allowCoreThreadTimeOut(true);
                return pool;
            });

    // An add-on that blocks inside its calls holds at most this many of the pool's four threads.
    static final int MAX_CALLS_PER_ADDON = 3;
    private static final Map<String, AtomicInteger> IN_POOL = new ConcurrentHashMap<>();

    public record Library(String key, String addonId, LibraryProvider provider) {}

    public record Resolver(String addonId, String prefix, MediaResolver resolver) {}

    public record Visual(String key, String addonId, VisualizerFactory factory) {}

    public record Loaded(String id, Side side, SoundstageAddon addon) {}

    public record Share(String addonId, ReceiverShare share) {}

    private static volatile Share RECEIVER_SHARE;

    public static final int MAX_RELOAD_SUMMARY = 200;

    private static final Set<Side> LOADED = EnumSet.noneOf(Side.class);
    private static final Map<String, Library> LIBRARIES = new ConcurrentHashMap<>();
    private static final List<String> LIBRARY_ORDER = new CopyOnWriteArrayList<>();
    private static final List<Resolver> RESOLVERS = new CopyOnWriteArrayList<>();
    // Read for every display block each frame, so readers share one unchanging list, replaced when one is added.
    private static volatile List<Visual> visualizers = List.of();
    private static final long WARN_EVERY_NANOS = 60_000_000_000L;
    private static final Map<String, long[]> WARNED = new HashMap<>();
    private static final List<Loaded> ADDONS = new CopyOnWriteArrayList<>();

    private Addons() {}

    public static synchronized void load(Side side) {
        if (!LOADED.add(side)) return;
        for (SoundstageAddon addon : discover()) {
            String id;
            try {
                id = addon.id();
            } catch (Throwable t) {
                LOGGER.warn("the add-on {} could not name itself and was not loaded: {}",
                        addon.getClass().getName(), t.toString());
                continue;
            }
            if (id == null || !ID.matcher(id).matches()) {
                LOGGER.warn("the add-on {} has an id ({}) that is not 1 to 32 of a-z, 0-9 and _, so it "
                        + "was not loaded.", addon.getClass().getName(), id);
                continue;
            }
            String minimum;
            try {
                minimum = addon.minimumApi();
            } catch (Throwable t) {
                minimum = null;
            }
            if (loaded(id, side)) {
                LOGGER.warn("two add-ons are named {}, so {} was not loaded.", id,
                        addon.getClass().getName());
                continue;
            }
            if (!SoundstageApi.satisfies(minimum)) {
                LOGGER.warn("the add-on {} needs Soundstage's add-on API {}, and this Soundstage has {}; "
                        + "it was not loaded.", id, minimum, SoundstageApi.VERSION);
                continue;
            }
            try {
                addon.register(new AddonRegistrar(id, side), side);
                ADDONS.add(new Loaded(id, side, addon));
                LOGGER.info("loaded the add-on {} ({} side).", id, side == Side.SERVER ? "server"
                        : "client");
            } catch (Throwable t) {
                LOGGER.warn("the add-on {} failed to register on the {} side: {}", id, side, t.toString());
            }
        }
    }

    private static boolean loaded(String id, Side side) {
        for (Loaded loaded : ADDONS) {
            if (loaded.id().equals(id) && loaded.side() == side) return true;
        }
        return false;
    }

    public static CompletableFuture<List<PlayerText>> reload(Side side) {
        List<CompletableFuture<PlayerText>> answers = new ArrayList<>();
        for (Loaded loaded : ADDONS) {
            if (loaded.side() != side) continue;
            CompletableFuture<String> summary = call(loaded.id(), "reload",
                    () -> CompletableFuture.completedFuture(loaded.addon().reload()));
            answers.add(summary.handle((text, failure) -> reloadSummary(loaded.id(), text)));
        }
        return CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new))
                .thenApply(done -> answers.stream().map(CompletableFuture::join).toList());
    }

    // The add-on's own line stays as it wrote it; what Soundstage says for it (nothing said, no answer) is a key.
    static PlayerText reloadSummary(String id, String text) {
        String key = "chat.soundstage.reload.addon_";
        if (text == null) return PlayerText.of(key + "failed", id);
        String line = text.strip().replace('\r', ' ').replace('\n', ' ');
        if (line.isEmpty()) return PlayerText.of(key + "done", id);
        return PlayerText.of(key + "line", id, PlayerText.plain(line.length() > MAX_RELOAD_SUMMARY
                ? line.substring(0, MAX_RELOAD_SUMMARY) : line));
    }

    static List<SoundstageAddon> discover() {
        List<SoundstageAddon> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<ClassLoader> loaders = new ArrayList<>();
        loaders.add(Addons.class.getClassLoader());
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        if (context != null && context != Addons.class.getClassLoader()) loaders.add(context);
        for (ClassLoader loader : loaders) {
            Iterator<SoundstageAddon> each;
            try {
                each = ServiceLoader.load(SoundstageAddon.class, loader).iterator();
            } catch (ServiceConfigurationError | RuntimeException e) {
                LOGGER.warn("add-ons could not be looked up: {}", e.toString());
                continue;
            }
            while (true) {
                try {
                    if (!each.hasNext()) break;
                    SoundstageAddon addon = each.next();
                    if (seen.add(addon.getClass().getName())) found.add(addon);
                } catch (ServiceConfigurationError | LinkageError e) {
                    LOGGER.warn("an add-on could not be loaded: {}", e.toString());
                }
            }
        }
        return found;
    }

    static Path configDir() {
        return Platform.configDirectory();
    }

    static synchronized void addLibrary(String addonId, LibraryProvider provider) {
        String id = safe(addonId, "library", provider::id);
        if (id == null || !ID.matcher(id).matches()) {
            warn(addonId, "library", "a library's id must be 1 to 32 of a-z, 0-9 and _ (" + id + ")");
            return;
        }
        String key = addonId + ":" + id;
        if (LIBRARIES.containsKey(key) || LIBRARIES.size() >= MAX_LIBRARIES) {
            warn(addonId, "library", "the library " + key + " is already registered, or there are too many");
            return;
        }
        LIBRARIES.put(key, new Library(key, addonId, provider));
        LIBRARY_ORDER.add(key);
    }

    static synchronized void addResolver(String addonId, MediaResolver resolver) {
        String prefix = safe(addonId, "resolver", resolver::prefix);
        if (prefix == null || prefix.isBlank() || prefix.length() < 2 || prefix.length() > MAX_KEY
                || !prefix.endsWith(":") || prefix.contains("/") || prefix.startsWith("http")) {
            warn(addonId, "resolver", "a resolver's prefix must be a name ending in ':' (" + prefix + ")");
            return;
        }
        // One identifier must reach one resolver whatever order the add-ons load in.
        for (Resolver existing : RESOLVERS) {
            if (existing.prefix().startsWith(prefix) || prefix.startsWith(existing.prefix())) {
                warn(addonId, "resolver", "the prefix " + prefix + " overlaps " + existing.prefix() + ", claimed by "
                        + existing.addonId());
                return;
            }
        }
        RESOLVERS.add(new Resolver(addonId, prefix, resolver));
    }

    static synchronized void addVisualizer(String addonId, VisualizerFactory factory) {
        String id = safe(addonId, "visualizer", factory::id);
        if (id == null || !ID.matcher(id).matches()) {
            warn(addonId, "visualizer", "a visualizer's id must be 1 to 32 of a-z, 0-9 and _ (" + id + ")");
            return;
        }
        String key = addonId + ":" + id;
        if (visualizers.size() >= MAX_VISUALIZERS || visualizers.stream().anyMatch(v -> v.key().equals(key))) {
            warn(addonId, "visualizer", "the visualizer " + key + " is already registered, or there are too many");
            return;
        }
        List<Visual> added = new ArrayList<>(visualizers);
        added.add(new Visual(key, addonId, factory));
        visualizers = List.copyOf(added);
    }

    // A library that needs setting up is for operators alone: a player has nothing to do about it.
    public static List<Library> enabledLibraries(Requester viewer) {
        List<Library> enabled = new ArrayList<>();
        for (String key : LIBRARY_ORDER) {
            Library library = LIBRARIES.get(key);
            if (library != null && enabled(library) && shownTo(library, viewer)) enabled.add(library);
        }
        return enabled;
    }

    public static Library library(String key, Requester viewer) {
        Library library = enabledLibrary(key);
        return library != null && shownTo(library, viewer) ? library : null;
    }

    // Whoever may see it: naming where a queued track came from asks this.
    public static Library enabledLibrary(String key) {
        Library library = key == null ? null : LIBRARIES.get(key);
        return library != null && enabled(library) ? library : null;
    }

    public static LibraryStatus status(Library library, Requester viewer) {
        try {
            LibraryStatus status = library.provider().status(viewer);
            return status == null ? LibraryStatus.OK : status;
        } catch (Throwable t) {
            return LibraryStatus.OK;
        }
    }

    private static boolean enabled(Library library) {
        return Boolean.TRUE.equals(safe(library.addonId(), "library", library.provider()::enabled));
    }

    private static boolean shownTo(Library library, Requester viewer) {
        return viewer.operator() || status(library, viewer).state() != LibraryStatus.State.MISCONFIGURED;
    }

    public static boolean hasResolvers() {
        return !RESOLVERS.isEmpty();
    }

    public static Resolver resolverFor(String identifier) {
        if (identifier == null) return null;
        for (Resolver resolver : RESOLVERS) {
            if (identifier.startsWith(resolver.prefix())) return resolver;
        }
        return null;
    }

    // A resolver's answer: empty when it has no such item; null when it failed, took too long or was too busy.
    public static Optional<Resolved> resolve(Resolver resolver, String identifier, Requester requester)
            throws InterruptedException {
        try {
            return call(resolver.addonId(), "resolver", () -> resolver.resolver().resolve(identifier, requester))
                    .get(TIMEOUT_SECONDS + 1, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            return null;
        }
    }

    public static List<Visual> visualizers() {
        return visualizers;
    }

    // The scene shaders the visualizers name; one that fails to say is left out, and the log names its add-on.
    public static List<String> sceneShaders() {
        List<String> shaders = new ArrayList<>();
        for (Visual visual : visualizers) {
            String shader;
            try {
                shader = visual.factory().shader();
            } catch (RuntimeException | LinkageError e) {
                warn(visual.addonId(), "visualizer shader", e.toString());
                continue;
            }
            if (shader != null && !shader.isBlank()) shaders.add(shader.strip());
        }
        return shaders;
    }

    public static <T> CompletableFuture<T> call(String addonId, String kind,
                                                Supplier<CompletableFuture<T>> call) {
        return call(addonId, kind, call,
                new CompletableFuture<Void>().completeOnTimeout(null, TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }

    static <T> CompletableFuture<T> call(String addonId, String kind,
                                         Supplier<CompletableFuture<T>> call, CompletionStage<?> deadline) {
        CompletableFuture<T> out = new CompletableFuture<>();
        AtomicReference<CompletableFuture<T>> asked = new AtomicReference<>();
        AtomicInteger held = IN_POOL.computeIfAbsent(addonId, id -> new AtomicInteger());
        if (held.incrementAndGet() > MAX_CALLS_PER_ADDON) {
            held.decrementAndGet();
            warn(addonId, kind, "too many of its calls are still running");
            out.complete(null);
            return out;
        }
        // A call cancelled while it waits in the queue never runs its body, so its slot is given back by stop.
        AtomicBoolean started = new AtomicBoolean();
        AtomicBoolean released = new AtomicBoolean();
        Runnable release = () -> {
            if (released.compareAndSet(false, true)) held.decrementAndGet();
        };
        Future<?> task = null;
        try {
            Runnable work = () -> {
                started.set(true);
                try {
                    CompletableFuture<T> answer = call.get();
                    if (answer == null) {
                        out.complete(null);
                        return;
                    }
                    asked.set(answer);
                    if (out.isDone()) {
                        answer.cancel(true);
                        return;
                    }
                    answer.whenComplete((value, failure) -> {
                        if (out.isDone()) return;
                        if (failure != null) warn(addonId, kind, failure.toString());
                        out.complete(failure == null ? value : null);
                    });
                } catch (Throwable t) {
                    warn(addonId, kind, t.toString());
                    out.complete(null);
                } finally {
                    release.run();
                }
            };
            task = EXECUTOR.use(pool -> pool.submit(work));
        } catch (RejectedExecutionException e) {
            release.run();
            warn(addonId, kind, "too many add-on calls are waiting");
            out.complete(null);
        }
        Future<?> running = task;
        // Only a call that timed out or was called off is stopped: an answer leaves its worker alone.
        deadline.whenComplete((value, failure) -> {
            if (out.complete(null)) stop(running, asked.get(), started, release);
        });
        out.whenComplete((value, failure) -> {
            if (out.isCancelled()) stop(running, asked.get(), started, release);
        });
        return out;
    }

    private static void stop(Future<?> running, CompletableFuture<?> answer, AtomicBoolean started, Runnable release) {
        if (running != null && running.cancel(true) && !started.get()) release.run();
        if (answer != null && !answer.isDone()) answer.cancel(true);
    }

    // One line a minute for each add-on and kind of call, saying how many were held back since the last.
    public static void warn(String addonId, String kind, String what) {
        String key = addonId + "/" + kind;
        long now = System.nanoTime();
        long held;
        synchronized (WARNED) {
            long[] seen = WARNED.get(key);
            if (seen == null) {
                if (WARNED.size() >= 256) return;
                WARNED.put(key, new long[] {now, 0});
                held = 0;
            } else if (now - seen[0] < WARN_EVERY_NANOS) {
                seen[1]++;
                return;
            } else {
                held = seen[1];
                seen[0] = now;
                seen[1] = 0;
            }
        }
        LOGGER.warn("the add-on {} failed in its {}: {}{}", addonId, kind, LogText.withoutUrls(what),
                held == 0 ? "" : " (" + held + " more since the last line)");
    }

    static synchronized void addReceiverShare(String addonId, ReceiverShare share) {
        if (RECEIVER_SHARE != null) {
            warn(addonId, "receiver share", "a share is already registered by " + RECEIVER_SHARE.addonId());
            return;
        }
        RECEIVER_SHARE = new Share(addonId, share);
    }

    public static ReceiverShare receiverShare() {
        Share share = RECEIVER_SHARE;
        if (share == null) return null;
        Boolean available = safe(share.addonId(), "receiver share", share.share()::available);
        return Boolean.TRUE.equals(available) ? share.share() : null;
    }

    public static String shareTitle(ReceiverShare share) {
        String title = safe(shareAddon(), "receiver share", share::title);
        return title == null || title.isBlank() ? "gui.soundstage.receiver.share_title" : title;
    }

    public static void openShare(ReceiverShare share, ReceiverKey receiver, ReceiverPage over) {
        try {
            share.open(receiver, over);
        } catch (Throwable t) {
            warn(shareAddon(), "receiver share", t.toString());
        }
    }

    private static String shareAddon() {
        Share share = RECEIVER_SHARE;
        return share == null ? "?" : share.addonId();
    }

    // A wrong jar for the game (a LinkageError) would otherwise hide the add-on's part without a word.
    private static <T> T safe(String addonId, String kind, Supplier<T> read) {
        try {
            return read.get();
        } catch (Throwable t) {
            warn(addonId, kind, t.toString());
            return null;
        }
    }

    private record AddonRegistrar(String addonId, Side side) implements Registrar {
        @Override
        public void library(LibraryProvider provider) {
            if (provider != null) addLibrary(addonId, provider);
        }

        @Override
        public void resolver(MediaResolver resolver) {
            if (resolver != null) addResolver(addonId, resolver);
        }

        @Override
        public void visualizer(VisualizerFactory factory) {
            if (factory != null) addVisualizer(addonId, factory);
        }

        @Override
        public Path configDir() {
            return Addons.configDir();
        }

        @Override
        public LiveAudio liveAudio() {
            return LiveAudioHost.INSTANCE;
        }

        @Override
        public void receiverShare(ReceiverShare share) {
            if (share != null) addReceiverShare(addonId, share);
        }

        @Override
        public void settings(SettingsProvider provider) {
            if (provider != null && serverSide("settings")) AddonSettings.SERVER.add(addonId, provider);
        }

        @Override
        public Receivers receivers() {
            return side == Side.SERVER ? ReceiverDirectory.api(addonId) : Receivers.UNAVAILABLE;
        }

        @Override
        public void receiverListener(ReceiverListener listener) {
            if (listener != null && serverSide("receiver listener")) ReceiverHooks.listener(addonId, listener);
        }

        @Override
        public void startGate(StartGate gate) {
            if (gate != null && serverSide("start gate")) ReceiverHooks.startGate(addonId, gate);
        }

        @Override
        public void actionGate(ActionGate gate) {
            if (gate != null && serverSide("action gate")) ReceiverHooks.actionGate(addonId, gate);
        }

        @Override
        public void listenerMute(ListenerMute mute) {
            if (mute != null && serverSide("listener mute")) ReceiverHooks.mute(addonId, mute);
        }

        @Override
        public void command(AddonCommand command) {
            if (command != null && serverSide("command")) ReceiverHooks.command(addonId, command);
        }

        // A server part registered from the client side would do nothing; the log says so instead of staying quiet.
        private boolean serverSide(String kind) {
            if (side == Side.SERVER) return true;
            LOGGER.warn("the add-on {} registered a {} on the client side, where it does nothing", addonId,
                    kind);
            return false;
        }
    }
}
