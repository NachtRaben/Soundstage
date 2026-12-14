package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.listen.Fetcher;
import com.nachtraben.soundstage.core.listen.ListenedStream;
import com.nachtraben.soundstage.core.listen.ListenerSessions;
import com.nachtraben.soundstage.hive365.StationHttp;
import dev.armadeus.armalib.net.ScreenedHttp;
import dev.armadeus.armalib.ui.UiToast;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// This game's own connections to the items it fetches itself: one per item, shared by every receiver the server
// says this player hears playing it, and closed a while after the last of them stops.
public final class ListenerStreams {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final ListenerSessions<BlockPos> SESSIONS = new ListenerSessions<>(ListenerStreams::known);
    private static final Map<String, ListenedStream> OPEN = new ConcurrentHashMap<>();
    private static final Set<String> UNKNOWN_REPORTED = ConcurrentHashMap.newKeySet();
    // Enough to name every odd key a real server sends; a server naming endless new ones is not logged without end.
    private static final int UNKNOWN_REPORT_LIMIT = 64;

    private ListenerStreams() {}

    // True when this game plays the item for the receiver; a key it doesn't know plays nothing.
    static synchronized boolean heard(String key, BlockPos receiver) {
        ListenerSessions.Heard heard = SESSIONS.heard(key, receiver, System.nanoTime());
        if (heard == ListenerSessions.Heard.UNKNOWN) {
            if (UNKNOWN_REPORTED.size() < UNKNOWN_REPORT_LIMIT && UNKNOWN_REPORTED.add(key)) {
                LOGGER.warn("The server named an item this game can't fetch itself ({}), so it plays nothing", key);
            }
            return false;
        }
        if (heard == ListenerSessions.Heard.OPENS && !OPEN.containsKey(key)) OPEN.put(key, start(key));
        return true;
    }

    // Only a station on this game's own built-in list; any other key plays nothing.
    static boolean known(String key) {
        return Fetcher.stationOf(key) != null;
    }

    private static ListenedStream start(String key) {
        FeaturedStation station = Fetcher.stationOf(key);
        return ListenedStream.start(key, station.streamUrl(), ListenerStreams::open, new Sink(key, station.name()));
    }

    static void left(BlockPos receiver) {
        SESSIONS.left(receiver, System.nanoTime());
    }

    static synchronized void tick() {
        for (String key : SESSIONS.closing(System.nanoTime())) close(key);
    }

    // Leaving the world or its dimension closes every connection at once.
    static synchronized void clear() {
        SESSIONS.clear();
        UNKNOWN_REPORTED.clear();
        for (String key : new ArrayList<>(OPEN.keySet())) close(key);
    }

    static ScreenedHttp.Response open(String url) throws IOException, InterruptedException {
        return StationHttp.listen(url);
    }

    private static void close(String key) {
        ListenedStream stream = OPEN.remove(key);
        if (stream != null) stream.close();
    }

    private static final class Sink implements ListenedStream.Sink {
        private final String key;
        private final String name;
        private volatile boolean failing;

        Sink(String key, String name) {
            this.key = key;
            this.name = name;
        }

        @Override
        public void frame(long sequence, byte[] pcm, boolean resumedAfterGap) {
            for (BlockPos receiver : SESSIONS.receivers(key, System.nanoTime())) {
                AudioDecoder.playListened(receiver, key, sequence, pcm, resumedAfterGap);
            }
        }

        @Override
        public void playing() {
            if (failing) LOGGER.info("Soundstage reached the station {} again", name);
            failing = false;
        }

        // Said once until the station plays again; the retries after it are quiet.
        @Override
        public void failed(String why, long retryMillis) {
            if (failing) {
                LOGGER.debug("The station {} is still out of reach: {}", name, why);
                return;
            }
            failing = true;
            LOGGER.warn("Soundstage could not reach the station {}: {}; trying again in {} s", name, why,
                    retryMillis / 1000);
            Minecraft.getInstance().execute(() -> {
                if (!SESSIONS.open(key)) return;
                UiToast.builder("soundstage:listen:" + key)
                        .heading(Component.translatable("soundstage.toast.station_unreachable"))
                        .title(name)
                        .subtitle(I18n.get("soundstage.toast.station_retrying"))
                        .show();
            });
        }
    }
}
