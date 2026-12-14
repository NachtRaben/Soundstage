package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.addon.Requesters;
import com.nachtraben.soundstage.audio.ReceiverActions;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.video.MediaListing;
import com.nachtraben.soundstage.Lifetimes;
import com.nachtraben.soundstage.network.ClientBudget;
import com.nachtraben.soundstage.network.MediaBrowseReplyS2CPacket;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MediaBrowseRequests {

    private static final LifetimeExecutor<ExecutorService> EXECUTOR = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Media-Browse", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));

    private record Browsed(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final Map<UUID, Browsed> LAST = new ConcurrentHashMap<>();

    private MediaBrowseRequests() {}

    public static void handle(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (!ClientBudget.MEDIA_LISTINGS.take(player.getUUID(), System.nanoTime())) return;
        LAST.put(player.getUUID(), new Browsed(level.dimension(), pos.immutable()));
        send(level, player, pos);
    }

    public static int refreshOpen(MinecraftServer server) {
        int sent = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Browsed browsed = LAST.get(player.getUUID());
            if (browsed == null) continue;
            ServerLevel level = Players.level(player);
            if (!level.dimension().equals(browsed.dimension())) continue;
            if (!IAudioReceiver.withinControlRange(player, browsed.pos())) continue;
            if (!(WorldAccess.blockEntityIfLoaded(level, browsed.pos()) instanceof IAudioReceiver receiver)) continue;
            if (ReceiverActions.refusal(level, browsed.pos(), receiver, player, Action.ADD) != null) continue;
            send(level, player, browsed.pos());
            sent++;
        }
        return sent;
    }

    public static void forget(UUID player) {
        LAST.remove(player);
    }

    private static void send(ServerLevel level, ServerPlayer player, BlockPos pos) {
        boolean folder = SoundstageConfig.get().enableMediaFolder();
        List<MediaBrowseReplyS2CPacket.Tab> libraries = LibraryBrowseRequests.tabs(Requesters.of(player));
        EXECUTOR.execute(() -> {
            MediaListing.Result result = folder ? MediaFolder.listNames() : null;
            level.getServer().execute(() ->
                    Network.sendToPlayer(player, new MediaBrowseReplyS2CPacket(pos,
                            result == null ? List.of() : result.names(), result != null && result.truncated(), folder,
                            result != null && result.unreadable(), libraries)));
        });
    }
}
