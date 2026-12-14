package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.HiveLists;
import com.nachtraben.soundstage.core.hive365.HiveListsJson;
import com.nachtraben.soundstage.hive365.network.HiveListS2CPacket;
import com.sedmelluq.discord.lavaplayer.tools.JsonBrowser;
import dev.armadeus.armalib.core.network.HandlerThread;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

// The station's lists for players watching its displays, fetched only while one of the server's receivers plays it.
public final class HiveListsFeed {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // The app fetches each list when it opens; a server running for hours refreshes them this often.
    private static final long TOP40_MILLIS = TimeUnit.MINUTES.toMillis(30);
    private static final long NEWS_MILLIS = TimeUnit.MINUTES.toMillis(30);
    private static final long SCHEDULE_MILLIS = TimeUnit.MINUTES.toMillis(15);
    // A failed fetch is tried again after 10 s, then 20 s and so on, up to five minutes.
    private static final long RETRY_MILLIS = TimeUnit.SECONDS.toMillis(10);
    private static final long RETRY_MAX_MILLIS = TimeUnit.MINUTES.toMillis(5);
    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(DaemonThreads.named("Soundstage-Hive365-Lists"));
    private static final ExecutorService FETCHES =
            Executors.newFixedThreadPool(2, DaemonThreads.named("Soundstage-Hive365-Fetch"));
    private static final Map<String, Station> STATIONS = new HashMap<>();
    // Which version of each part each player last got, by station; a part goes out only when it moved on.
    private static final Map<String, Map<UUID, int[]>> TOLD = new HashMap<>();

    private HiveListsFeed() {}

    public static void register() {
        Network.playToClient(HiveListS2CPacket.PAYLOAD, HandlerThread.MAIN);
    }

    // A station's lists live as long as its song info connection, which can outlast a server run by its linger, so a
    // world reopened within it finds them; only what each player was told belongs to the run.
    public static void serverStopped() {
        TIMER.execute(() -> {
            synchronized (HiveListsFeed.class) {
                TOLD.clear();
            }
        });
    }

    public static synchronized void forget(UUID player) {
        for (Map<UUID, int[]> told : TOLD.values()) told.remove(player);
    }

    // A station's song info connection opened on this server; its backend comes from the server's own lookup.
    public static void opened(FeaturedStation playing) {
        TIMER.execute(() -> {
            FeaturedStation station = ServerVotes.station(playing.id());
            if (station == null || station.backendUrl() == null || station.backendUrl().isBlank()) return;
            synchronized (HiveListsFeed.class) {
                STATIONS.computeIfAbsent(station.id(), id -> new Station(station)).start();
            }
        });
    }

    public static void closed(FeaturedStation playing) {
        TIMER.execute(() -> {
            synchronized (HiveListsFeed.class) {
                Station st = STATIONS.remove(playing.id());
                if (st != null) st.stop();
                TOLD.remove(playing.id());
            }
        });
    }

    // A now-playing answer or publication; its song_history is the History page's recently played.
    public static void heard(FeaturedStation playing, JsonBrowser np) {
        List<HiveLists.Played> recent = HiveListsJson.recent(np, playing::isPlaceholderArt);
        if (recent.isEmpty()) return;
        TIMER.execute(() -> {
            synchronized (HiveListsFeed.class) {
                Station st = STATIONS.get(playing.id());
                if (st != null) st.update(HiveLists.Part.RECENT, recent);
            }
        });
    }

    // Called each turn of a receiver's display relay with the players watching its displays: each gets the parts
    // that changed since it last heard them, and nothing otherwise.
    public static void watching(String stationId, Collection<ServerPlayer> players) {
        List<Runnable> sends = new ArrayList<>();
        synchronized (HiveListsFeed.class) {
            Station st = STATIONS.get(stationId);
            if (st == null || players.isEmpty()) return;
            Map<UUID, int[]> told = TOLD.computeIfAbsent(stationId, id -> new HashMap<>());
            for (ServerPlayer player : players) {
                int[] had = told.computeIfAbsent(player.getUUID(), id -> new int[HiveLists.Part.values().length]);
                for (HiveLists.Part part : HiveLists.Part.values()) {
                    HiveListS2CPacket packet = st.packets.get(part);
                    int version = st.versions[part.ordinal()];
                    if (packet == null || had[part.ordinal()] == version) continue;
                    had[part.ordinal()] = version;
                    sends.add(() -> Network.sendToPlayer(player, packet));
                }
            }
        }
        for (Runnable send : sends) {
            try {
                send.run();
            } catch (RuntimeException e) {
                LOGGER.warn("A Hive365 list could not be sent: {}", e.toString());
            }
        }
    }

    private static final class Station {
        private final FeaturedStation station;
        private HiveLists lists;
        private final Map<HiveLists.Part, HiveListS2CPacket> packets = new EnumMap<>(HiveLists.Part.class);
        private final int[] versions = new int[HiveLists.Part.values().length];
        private final Map<HiveLists.Part, Long> due = new EnumMap<>(HiveLists.Part.class);
        private final boolean[] fetching = new boolean[HiveLists.Part.values().length];
        private final int[] failures = new int[HiveLists.Part.values().length];
        private ScheduledFuture<?> poll;

        Station(FeaturedStation station) {
            this.station = station;
            this.lists = HiveLists.empty(station.id());
        }

        void start() {
            if (poll != null) return;
            poll = TIMER.scheduleWithFixedDelay(this::tick, 0, 5, TimeUnit.SECONDS);
        }

        void stop() {
            if (poll != null) poll.cancel(false);
            poll = null;
        }

        private void tick() {
            synchronized (HiveListsFeed.class) {
                if (poll == null) return;
                long now = System.currentTimeMillis();
                fetch(HiveLists.Part.TOP40, "/top40", TOP40_MILLIS, now);
                fetch(HiveLists.Part.NEWS, "/announcement", NEWS_MILLIS, now);
                fetch(HiveLists.Part.SCHEDULE, "/schedule", SCHEDULE_MILLIS, now);
            }
        }

        // One fetch in flight per list; a failed one keeps the last good list and is retried with a growing wait.
        private void fetch(HiveLists.Part part, String path, long every, long now) {
            if (fetching[part.ordinal()] || due.getOrDefault(part, 0L) > now) return;
            fetching[part.ordinal()] = true;
            due.put(part, now + RETRY_MILLIS);
            String url = station.backendUrl() + path;
            StationHttp.get(url).handleAsync((body, error) -> {
                if (error != null) {
                    LOGGER.info("{} {} list could not be fetched: {}", station.name(),
                            part.name().toLowerCase(Locale.ROOT), StationHttp.why(error));
                    return null;
                }
                try {
                    return switch (part) {
                        case TOP40 -> HiveListsJson.top40(body, station::isPlaceholderArt);
                        case NEWS -> HiveListsJson.news(body);
                        case SCHEDULE -> HiveListsJson.schedule(body, station.autoDjName(),
                                System.currentTimeMillis());
                        case RECENT -> List.of();
                    };
                } catch (IOException | RuntimeException e) {
                    LOGGER.info("{} {} list could not be read: {}", station.name(),
                            part.name().toLowerCase(Locale.ROOT), e.toString());
                    return null;
                }
            }, FETCHES).thenAcceptAsync(got -> {
                synchronized (HiveListsFeed.class) {
                    fetching[part.ordinal()] = false;
                    if (got == null) {
                        int n = Math.min(failures[part.ordinal()]++, 5);
                        due.put(part, System.currentTimeMillis() + Math.min(RETRY_MAX_MILLIS, RETRY_MILLIS << n));
                        return;
                    }
                    failures[part.ordinal()] = 0;
                    due.put(part, System.currentTimeMillis() + every);
                    update(part, got);
                }
            }, TIMER);
        }

        void update(HiveLists.Part part, List<?> list) {
            if (poll == null) return;
            lists = lists.with(part, list);
            byte[] data = lists.encode(part);
            HiveListS2CPacket last = packets.get(part);
            if (last != null && Arrays.equals(data, last.data())) return;
            packets.put(part, new HiveListS2CPacket(station.id(), part, data));
            versions[part.ordinal()]++;
        }
    }
}
