package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.core.hive365.HiveLists;
import com.nachtraben.soundstage.hive365.network.HiveListS2CPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

// The lists this game last heard from its server, by station; a page compares stamp() to know when to rebuild.
public final class HiveListsClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final Map<String, HiveLists> LISTS = new HashMap<>();
    private static final Map<String, Map<HiveLists.Part, Boolean>> HEARD = new HashMap<>();
    // A server names its own stations; this many is far more than any lists a game holds.
    private static final int MAX_STATIONS = 32;
    private static volatile long stamp;

    private HiveListsClient() {}

    public static void register() {
        ClientNetwork.handle(HiveListS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> take(payload.stationId(), payload.part(), payload.data())));
    }

    public static synchronized HiveLists get(String stationId) {
        HiveLists lists = LISTS.get(stationId);
        return lists == null ? HiveLists.empty(stationId) : lists;
    }

    // Whether the server has sent this part since the game joined; the app shows its loading state until then.
    public static synchronized boolean heard(String stationId, HiveLists.Part part) {
        return HEARD.getOrDefault(stationId, Map.of()).getOrDefault(part, false);
    }

    public static long stamp() {
        return stamp;
    }

    public static synchronized void take(String stationId, HiveLists.Part part, byte[] data) {
        if (!LISTS.containsKey(stationId) && LISTS.size() >= MAX_STATIONS) return;
        try {
            LISTS.put(stationId, get(stationId).decode(part, data));
            HEARD.computeIfAbsent(stationId, id -> new HashMap<>()).put(part, true);
            stamp++;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("the server's {} list could not be read: {}", stationId, e.toString());
        }
    }

    public static synchronized void clear() {
        LISTS.clear();
        HEARD.clear();
        stamp++;
    }
}
