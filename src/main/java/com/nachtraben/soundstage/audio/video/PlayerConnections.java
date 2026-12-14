package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.video.PictureViewer;
import com.nachtraben.soundstage.core.video.ViewerBacklog;
import com.nachtraben.soundstage.core.video.ViewerLink;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// Each player's pictures from every receiver: what still waits to reach their game, and whether their connection
// keeps up. An entry is made on the server thread when the player first watches; the relays only look it up.
public final class PlayerConnections {

    private static final Map<UUID, PictureViewer<VideoRelay>> VIEWERS = new ConcurrentHashMap<>();
    // A marker a client could predict would let it echo what it never read.
    private static final SecureRandom MARKERS = new SecureRandom();

    private PlayerConnections() {
    }

    // A watch handled just after its player left must not make an entry nothing would remove.
    public static void track(ServerPlayer player) {
        if (player.hasDisconnected()) return;
        VIEWERS.computeIfAbsent(player.getUUID(), id -> new PictureViewer<>());
    }

    public static void forget(UUID player) {
        VIEWERS.remove(player);
    }

    public static void forgetReceiver(VideoRelay receiver) {
        for (PictureViewer<VideoRelay> viewer : VIEWERS.values()) viewer.link().forget(receiver);
    }

    public static void forgetAll() {
        VIEWERS.clear();
    }

    public static @Nullable PictureViewer<VideoRelay> viewer(UUID player) {
        return VIEWERS.get(player);
    }

    public static void picturesSent(ServerPlayer player, VideoRelay receiver, long bytes, long nowNanos) {
        PictureViewer<VideoRelay> viewer = VIEWERS.get(player.getUUID());
        if (viewer != null) viewer.sent(receiver, bytes, nowNanos);
    }

    public static long mark(ServerPlayer player, long nowNanos) {
        PictureViewer<VideoRelay> viewer = VIEWERS.get(player.getUUID());
        return viewer == null ? ViewerBacklog.NO_MARK : viewer.mark(nowNanos, MARKERS);
    }

    public static void echoed(ServerPlayer player, long marker) {
        PictureViewer<VideoRelay> viewer = VIEWERS.get(player.getUUID());
        if (viewer != null) viewer.echoed(marker);
    }

    public static boolean maySend(ServerPlayer player, VideoRelay receiver, long receiverBytesPerSecond,
                                  long nowNanos, boolean kept) {
        PictureViewer<VideoRelay> viewer = VIEWERS.get(player.getUUID());
        return viewer != null && viewer.maySend(receiver, receiverBytesPerSecond, nowNanos, kept);
    }

    public static @Nullable ViewerLink<VideoRelay> link(UUID player) {
        PictureViewer<VideoRelay> viewer = viewer(player);
        return viewer == null ? null : viewer.link();
    }

    public static boolean held(UUID player, VideoRelay receiver) {
        ViewerLink<VideoRelay> link = link(player);
        return link != null && link.held(receiver);
    }
}
