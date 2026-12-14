package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.audio.media.PanelStats;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Operators;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// The operators who have the Video Decoders panel or a receiver's Stats tab open, and the one packet a second they are
// sent while they do: the whole server's figures, and those of the receiver each asked at.
public final class VideoStatsViewers {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    // The panel repeats its request every five seconds, so a viewer who stops is forgotten after three of them.
    public static final long FORGET_AFTER_MILLIS = 15_000;

    private record Viewer(ResourceKey<Level> dimension, BlockPos pos, long seenMillis) {
        Place place() {
            return new Place(dimension, pos);
        }
    }

    private record Place(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final Map<UUID, Viewer> VIEWERS = new ConcurrentHashMap<>();
    private static ScheduledExecutorService ticker;
    private static volatile MinecraftServer server;
    private static boolean tickFailed;

    private VideoStatsViewers() {}

    public static int viewers() {
        return VIEWERS.size();
    }

    static void handleRequest(ServerPlayer player, VideoServerStatsRequestC2SPacket packet) {
        if (!packet.open()) {
            VIEWERS.remove(player.getUUID());
            return;
        }
        if (!mayView(player, packet.pos())) return;
        if (!PacketThrottle.tryAcquire(PacketThrottle.Kind.VIDEO_STATS_REQUEST, player.getUUID(),
                System.nanoTime() / 1_000_000L)) {
            return;
        }
        Viewer viewer = new Viewer(Players.level(player).dimension(), packet.pos().immutable(),
                System.currentTimeMillis());
        Viewer before = VIEWERS.put(player.getUUID(), viewer);
        MinecraftServer here = Players.level(player).getServer();
        start(here);
        if (before == null || !before.place().equals(viewer.place())) {
            Network.sendToPlayer(player, new VideoServerStatsS2CPacket(packet.pos(), PanelStats.build(),
                    PanelStats.receiver(viewer.dimension(), viewer.pos())));
        }
    }

    public static void forgetPlayer(UUID player) {
        VIEWERS.remove(player);
    }

    public static boolean operator(ServerPlayer player) {
        return Operators.isOperator(player);
    }

    // Figures are an operator's alone, at a receiver within reach.
    static boolean mayView(ServerPlayer player, BlockPos pos) {
        return operator(player) && IAudioReceiver.withinControlRange(player, pos)
                && WorldAccess.blockEntityIfLoaded(Players.level(player), pos) instanceof IAudioReceiver;
    }

    public static synchronized void forgetAll() {
        VIEWERS.clear();
        stop();
        server = null;
    }

    // After an operator's change or check, the panel need not wait for the next second.
    public static void pushNow(MinecraftServer from) {
        if (VIEWERS.isEmpty()) return;
        ServerVideoStats stats = PanelStats.build();
        Map<Place, ReceiverStats> receivers = receivers();
        from.execute(() -> send(from, stats, receivers));
    }

    // From a thread of the mod's own: the figures are read on the server thread, as after an operator's change.
    public static void pushNow() {
        MinecraftServer from = server;
        if (from == null || VIEWERS.isEmpty()) return;
        from.execute(() -> fill(from));
    }

    private static void fill(MinecraftServer from) {
        try {
            pushNow(from);
        } catch (RuntimeException e) {
            if (!tickFailed) {
                tickFailed = true;
                LOGGER.error("The Video Decoders panel and Stats could not be filled; later failures are not logged.",
                        e);
            }
        }
    }

    private static Map<Place, ReceiverStats> receivers() {
        Map<Place, ReceiverStats> out = new HashMap<>();
        for (Viewer viewer : VIEWERS.values()) {
            out.computeIfAbsent(viewer.place(), place -> PanelStats.receiver(place.dimension(), place.pos()));
        }
        return out;
    }

    private static synchronized void start(MinecraftServer from) {
        server = from;
        if (ticker != null) return;
        ticker = DaemonThreads.singleScheduled("Soundstage-Video-Panel");
        ticker.scheduleWithFixedDelay(VideoStatsViewers::tick, 1, 1, TimeUnit.SECONDS);
    }

    private static synchronized void stop() {
        if (ticker == null) return;
        ticker.shutdownNow();
        ticker = null;
    }

    // Decided under start's lock: a viewer added after the ticker saw none keeps it, or starts a new one.
    private static synchronized boolean stopIfIdle() {
        if (!VIEWERS.isEmpty() && server != null) return false;
        stop();
        return true;
    }

    private static void tick() {
        long now = System.currentTimeMillis();
        VIEWERS.values().removeIf(viewer -> now - viewer.seenMillis() > FORGET_AFTER_MILLIS);
        MinecraftServer from = server;
        if ((VIEWERS.isEmpty() || from == null) && stopIfIdle()) return;
        if (from == null) return;
        from.execute(() -> fill(from));
    }

    private static void send(MinecraftServer from, ServerVideoStats stats, Map<Place, ReceiverStats> receivers) {
        for (Map.Entry<UUID, Viewer> entry : VIEWERS.entrySet()) {
            ServerPlayer player = from.getPlayerList().getPlayer(entry.getKey());
            Viewer viewer = entry.getValue();
            if (player == null || !Players.level(player).dimension().equals(viewer.dimension())
                    || !mayView(player, viewer.pos())) {
                VIEWERS.remove(entry.getKey(), viewer);
                continue;
            }
            Network.sendToPlayer(player, new VideoServerStatsS2CPacket(viewer.pos(), stats,
                    receivers.get(viewer.place())));
        }
    }
}
