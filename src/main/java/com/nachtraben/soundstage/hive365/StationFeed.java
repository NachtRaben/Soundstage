package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.core.hive365.CentrifugoLines;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.armadeus.armaweave.net.WebSocketConnection;
import dev.armadeus.armaweave.net.WebSocketListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

// One station's now-playing connection and its retries. Everything that touches the clock, the timer or the network
// comes through Env, so a test drives it with a fake clock and a fake connection.
final class StationFeed {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    static final long LINGER_MILLIS = 30_000;
    static final long FIRST_RETRY_MILLIS = 1_000;
    static final long MAX_RETRY_MILLIS = 60_000;
    static final long WATCH_MILLIS = 15_000;
    // A connection that has not completed its handshake by then is dead; the transport's own wait is minutes.
    static final long HANDSHAKE_MILLIS = 15_000;

    interface Env {
        long now();

        void execute(Runnable task);

        // The returned Runnable cancels.
        Runnable schedule(Runnable task, long delayMillis);

        Runnable every(Runnable task, long periodMillis);

        CompletableFuture<WebSocketConnection> connect(String url, WebSocketListener listener);

        CompletableFuture<String> fetch(String url);

        // True when this feed was removed from the registry; false when a receiver joined it first.
        boolean retire(StationFeed feed);

        void opened(FeaturedStation station);

        void closed(FeaturedStation station);

        void heard(FeaturedStation station, JsonBrowser np);
    }

    private final FeaturedStation station;
    private final Env env;
    private final Set<Consumer<StationNowPlaying>> listeners = ConcurrentHashMap.newKeySet();
    private volatile StationNowPlaying last;
    private volatile Link link;
    private volatile long heardAt;
    private volatile boolean open;
    private long retryMillis = FIRST_RETRY_MILLIS;
    private Runnable linger;
    private Runnable watch;
    private volatile int attempt;

    StationFeed(FeaturedStation station, Env env) {
        this.station = station;
        this.env = env;
    }

    FeaturedStation station() {
        return station;
    }

    StationNowPlaying last() {
        return last;
    }

    boolean hasListeners() {
        return !listeners.isEmpty();
    }

    void add(Consumer<StationNowPlaying> listener) {
        listeners.add(listener);
        StationNowPlaying now = last;
        if (now != null) listener.accept(now);
        env.execute(() -> {
            if (linger != null) {
                linger.run();
                linger = null;
            }
            if (!open) start();
        });
    }

    void remove(Consumer<StationNowPlaying> listener) {
        listeners.remove(listener);
        if (!listeners.isEmpty()) return;
        env.execute(() -> {
            if (linger != null || !listeners.isEmpty()) return;
            linger = env.schedule(this::closeIfIdle, LINGER_MILLIS);
        });
    }

    // Decided under the registry's lock, so a join either keeps this feed or finds none and makes another.
    private void closeIfIdle() {
        linger = null;
        if (!env.retire(this)) return;
        open = false;
        attempt++;
        if (watch != null) watch.run();
        watch = null;
        dropLink();
        env.closed(station);
    }

    private void start() {
        open = true;
        env.opened(station);
        int mine = ++attempt;
        fetchRest(mine);
        heardAt = env.now();
        Link mineLink = new Link(mine, heardAt);
        link = mineLink;
        if (watch == null) watch = env.every(this::checkSilence, WATCH_MILLIS);
        env.connect(station.socketUrl(), mineLink).whenComplete((ws, error) -> env.execute(() -> {
            if (mine != attempt || !open) {
                if (ws != null) ws.close();
                return;
            }
            if (error != null) {
                LOGGER.info("{} song info connection failed: {}", station.name(), StationHttp.why(error));
                fail(mine, error);
                return;
            }
            mineLink.ws = ws;
        }));
    }

    void checkSilence() {
        Link now = link;
        if (!open || now == null) return;
        long quiet = env.now() - (now.opened ? heardAt : now.startedAt);
        if (!now.opened && quiet > HANDSHAKE_MILLIS) {
            retry(attempt, "no answer to the handshake");
        } else if (now.opened && quiet > CentrifugoLines.SILENT_DEAD_MILLIS) {
            retry(attempt, "no word for 90 seconds");
        }
    }

    private void dropLink() {
        Link old = link;
        link = null;
        if (old != null && old.ws != null) old.ws.close();
    }

    // A refused address or scheme is final: asking again can't change it, so the feed stays quiet until it is rejoined.
    private void fail(int which, Throwable error) {
        if (which != attempt || !open) return;
        if (!ScreenedHttp.Failure.isFinal(error)) {
            retry(which, StationHttp.why(error));
            return;
        }
        dropLink();
        attempt++;
        LOGGER.info("{} song info connection refused, not trying again: {}", station.name(),
                StationHttp.why(error));
    }

    private void retry(int which, String why) {
        if (which != attempt || !open) return;
        dropLink();
        int next = ++attempt;
        long wait = retryMillis;
        retryMillis = Math.min(MAX_RETRY_MILLIS, retryMillis * 2);
        LOGGER.info("{} song info connection lost ({}), trying again in {} s", station.name(), why,
                wait / 1000);
        // With no listeners the linger closes the feed; a receiver that joins before that finds it still trying.
        env.schedule(() -> {
            if (next == attempt && open) start();
        }, wait);
    }

    private void fetchRest(int which) {
        env.fetch(station.nowPlayingUrl()).whenComplete((body, error) -> env.execute(() -> {
            if (which != attempt) return;
            if (error != null) {
                LOGGER.info("{} song info could not be fetched: {}", station.name(),
                        StationHttp.why(error));
                return;
            }
            try {
                JsonBrowser np = JsonBrowser.parse(body);
                publish(StationNowPlaying.of(station, np));
                env.heard(station, np);
            } catch (IOException | RuntimeException e) {
                LOGGER.info("{} song info could not be read: {}", station.name(), e.toString());
            }
        }));
    }

    private void publish(StationNowPlaying now) {
        if (now == null) return;
        last = now;
        for (Consumer<StationNowPlaying> listener : listeners) {
            try {
                listener.accept(now);
            } catch (RuntimeException e) {
                LOGGER.warn("A receiver failed to take {} song info", station.name(), e);
            }
        }
    }

    private void take(Link from, String text) {
        if (from != link) return;
        List<String> lines = CentrifugoLines.split(text);
        retryMillis = FIRST_RETRY_MILLIS;
        for (String line : lines) {
            if (CentrifugoLines.isPing(line)) {
                from.ws.sendText(CentrifugoLines.PING);
                continue;
            }
            JsonBrowser np = CentrifugoLines.nowPlaying(line, station.channel());
            if (np == null) continue;
            publish(StationNowPlaying.of(station, np));
            env.heard(station, np);
        }
    }

    // One connection's events, which come on the connection's own thread: the work goes to the station thread.
    final class Link implements WebSocketListener {
        private final int which;
        private final long startedAt;
        private volatile WebSocketConnection ws;
        private volatile boolean opened;

        Link(int which, long startedAt) {
            this.which = which;
            this.startedAt = startedAt;
        }

        @Override
        public void onOpen(WebSocketConnection connection) {
            ws = connection;
            env.execute(() -> {
                if (this != link || which != attempt) return;
                opened = true;
                heardAt = env.now();
                LOGGER.info("{} song info connection opened", station.name());
                connection.sendText(CentrifugoLines.subscribe(station.channel()));
            });
        }

        @Override
        public void onText(String text) {
            heardAt = env.now();
            env.execute(() -> take(this, text));
        }

        @Override
        public void onClose(int code, String reason, boolean wasClean) {
            env.execute(() -> {
                if (this == link) retry(which, "closed " + code);
            });
        }

        @Override
        public void onError(IOException cause) {
            env.execute(() -> {
                if (this == link) fail(which, cause);
            });
        }
    }
}
