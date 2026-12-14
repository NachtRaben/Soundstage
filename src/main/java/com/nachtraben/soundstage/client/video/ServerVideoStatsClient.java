package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.network.VideoServerStatsRequestC2SPacket;
import com.nachtraben.soundstage.network.VideoServerStatsS2CPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import dev.armadeus.armalib.platform.client.event.ClientTickEvents;
import net.minecraft.core.BlockPos;

import java.util.LinkedHashMap;
import java.util.function.BiConsumer;

// The server's figures for an operator's Video Decoders panel and a receiver's Stats tab, while either is open.
public final class ServerVideoStatsClient {

    // The server forgets a panel that has not asked for three times this long.
    static final long KEEP_ALIVE_MILLIS = 5_000;

    private static final Views VIEWS = new Views(
            (pos, open) -> ClientNetwork.sendToServer(new VideoServerStatsRequestC2SPacket(pos, open)));
    private static boolean registered;

    private ServerVideoStatsClient() {}

    public static ServerVideoStats latest() {
        return VIEWS.latest;
    }

    // The figures of the receiver at pos, or null until the server has sent them for it.
    public static ReceiverStats latestReceiver(BlockPos pos) {
        return VIEWS.receiver(pos);
    }

    public static boolean watching() {
        return VIEWS.watching != null;
    }

    public static void receive(VideoServerStatsS2CPacket packet) {
        VIEWS.receive(packet.pos(), packet.stats(), packet.receiver());
    }

    public static synchronized void open(BlockPos pos) {
        if (!registered) {
            registered = true;
            ClientTickEvents.POST.register(minecraft -> keepAlive(System.currentTimeMillis()));
        }
        VIEWS.open(pos.immutable(), System.currentTimeMillis());
    }

    public static synchronized void close(BlockPos pos) {
        VIEWS.close(pos.immutable(), System.currentTimeMillis());
    }

    public static synchronized void forget() {
        VIEWS.forget();
    }

    private static synchronized void keepAlive(long now) {
        VIEWS.keepAlive(now);
    }

    // Every open view, counted by the receiver it shows, newest last. The server sends a player one receiver's figures,
    // so the newest view's receiver is asked for, and an older view's again as soon as every newer one has closed.
    static final class Views {
        private final BiConsumer<BlockPos, Boolean> ask;
        private final LinkedHashMap<BlockPos, Integer> open = new LinkedHashMap<>();
        private volatile ServerVideoStats latest;
        private volatile ReceiverStats latestReceiver;
        private volatile BlockPos watching;
        private long askedAt;

        Views(BiConsumer<BlockPos, Boolean> ask) {
            this.ask = ask;
        }

        ReceiverStats receiver(BlockPos pos) {
            BlockPos at = watching;
            return at != null && at.equals(pos) ? latestReceiver : null;
        }

        void receive(BlockPos pos, ServerVideoStats stats, ReceiverStats receiver) {
            BlockPos at = watching;
            if (at == null || !at.equals(pos)) return;
            latest = stats;
            latestReceiver = receiver;
        }

        void open(BlockPos pos, long now) {
            Integer views = open.remove(pos);
            open.put(pos, views == null ? 1 : views + 1);
            watch(pos, now);
        }

        void close(BlockPos pos, long now) {
            Integer views = open.get(pos);
            if (views == null) return;
            if (views > 1) {
                open.put(pos, views - 1);
                return;
            }
            open.remove(pos);
            if (open.isEmpty()) {
                forget();
                ask.accept(pos, false);
            } else if (pos.equals(watching)) {
                BlockPos newest = null;
                for (BlockPos still : open.keySet()) newest = still;
                watch(newest, now);
            }
        }

        // The whole server's figures stay up across a change of receiver; only the receiver's own wait for the server.
        private void watch(BlockPos pos, long now) {
            if (!pos.equals(watching)) latestReceiver = null;
            watching = pos;
            askedAt = now;
            ask.accept(pos, true);
        }

        void keepAlive(long now) {
            BlockPos pos = watching;
            if (pos == null || now - askedAt < KEEP_ALIVE_MILLIS) return;
            askedAt = now;
            ask.accept(pos, true);
        }

        void forget() {
            open.clear();
            watching = null;
            latest = null;
            latestReceiver = null;
        }

        BlockPos watching() {
            return watching;
        }
    }
}
