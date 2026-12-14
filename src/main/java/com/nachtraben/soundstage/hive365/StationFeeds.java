package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.net.WebSocketConnection;
import dev.armadeus.armaweave.net.WebSocketListener;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

// One now-playing connection per featured station, shared by every receiver playing it.
public final class StationFeeds {
    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(DaemonThreads.named("Soundstage-Station"));
    private static final Map<String, StationFeed> FEEDS = new HashMap<>();
    private static final StationFeed.Env ENV = new LiveEnv();

    private StationFeeds() {}

    public interface Subscription {
        void close();
    }

    public static synchronized StationNowPlaying last(FeaturedStation station) {
        StationFeed feed = FEEDS.get(station.id());
        return feed == null ? null : feed.last();
    }

    public static synchronized Subscription join(FeaturedStation station, Consumer<StationNowPlaying> listener) {
        StationFeed feed = FEEDS.computeIfAbsent(station.id(), id -> new StationFeed(station, ENV));
        feed.add(listener);
        return () -> leave(feed, listener);
    }

    private static synchronized void leave(StationFeed feed, Consumer<StationNowPlaying> listener) {
        feed.remove(listener);
    }

    private static synchronized boolean retire(StationFeed feed) {
        if (feed.hasListeners()) return false;
        if (FEEDS.get(feed.station().id()) == feed) FEEDS.remove(feed.station().id());
        return true;
    }

    private static final class LiveEnv implements StationFeed.Env {
        @Override
        public long now() {
            return System.currentTimeMillis();
        }

        @Override
        public void execute(Runnable task) {
            TIMER.execute(task);
        }

        @Override
        public Runnable schedule(Runnable task, long delayMillis) {
            ScheduledFuture<?> later = TIMER.schedule(task, delayMillis, TimeUnit.MILLISECONDS);
            return () -> later.cancel(false);
        }

        @Override
        public Runnable every(Runnable task, long periodMillis) {
            ScheduledFuture<?> repeat = TIMER.scheduleAtFixedRate(task, periodMillis, periodMillis,
                    TimeUnit.MILLISECONDS);
            return () -> repeat.cancel(false);
        }

        @Override
        public CompletableFuture<WebSocketConnection> connect(String url, WebSocketListener listener) {
            return StationHttp.socket(url, listener);
        }

        @Override
        public CompletableFuture<String> fetch(String url) {
            return StationHttp.get(url);
        }

        @Override
        public boolean retire(StationFeed feed) {
            return StationFeeds.retire(feed);
        }

        @Override
        public void opened(FeaturedStation station) {
            HiveListsFeed.opened(station);
        }

        @Override
        public void closed(FeaturedStation station) {
            HiveListsFeed.closed(station);
        }

        @Override
        public void heard(FeaturedStation station, JsonBrowser np) {
            HiveListsFeed.heard(station, np);
        }
    }
}
