package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.api.LiveAudio;
import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.LiveFeed;
import com.nachtraben.soundstage.api.LiveStart;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.ReceiverNotices;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.network.ClientBudget;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import dev.armadeus.armalib.platform.Players;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.UUID;

public final class LiveAudioHost implements LiveAudio {

    static final LiveAudioHost INSTANCE = new LiveAudioHost();

    private static volatile MinecraftServer server;

    private LiveAudioHost() {
    }

    public static void serverStarting(MinecraftServer starting) {
        server = starting;
    }

    public static void serverStopped(MinecraftServer stopped) {
        if (server == stopped) server = null;
    }

    @Override
    public LiveStart start(UUID player, ReceiverKey receiver, String title, LiveFeed feed) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(receiver, "receiver");
        Objects.requireNonNull(feed, "feed");
        MinecraftServer current = server;
        long now = System.nanoTime();
        LiveStart refused = admit(player, current != null, current != null && current.isSameThread(), now);
        if (refused != null) {
            if (refused.outcome() == LiveStart.Outcome.BUSY && ClientBudget.LIVE_REFUSALS_TOLD.take(player, now)) {
                tooSoon(current, player, receiver);
            }
            return refused;
        }
        ServerPlayer sharer = current.getPlayerList().getPlayer(player);
        if (sharer == null) return LiveStart.refused(LiveStart.Outcome.UNAVAILABLE);
        return AudioManager.get().startLive(sharer, receiver, title, new HeldFeed(feed));
    }

    // Soundstage tells each refusal it makes itself, as it does a full server, so an add-on can stay quiet on BUSY.
    private static void tooSoon(MinecraftServer current, UUID player, ReceiverKey receiver) {
        ServerPlayer sharer = current.getPlayerList().getPlayer(player);
        if (sharer == null) return;
        ReceiverNotices.toPlayer(Players.level(sharer), new BlockPos(receiver.x(), receiver.y(), receiver.z()), sharer,
                PlayerText.of("chat.soundstage.live.too_soon"), Severity.REFUSED);
    }

    // A start from the wrong thread is the add-on's mistake and spends none of the player's budget.
    static @Nullable LiveStart admit(UUID player, boolean running, boolean onServerThread, long now) {
        if (!running) return LiveStart.refused(LiveStart.Outcome.UNAVAILABLE);
        if (!onServerThread) throw new IllegalStateException("Live audio is started on the server thread");
        return ClientBudget.LIVE_STARTS.take(player, now) ? null : LiveStart.refused(LiveStart.Outcome.BUSY);
    }

    // The add-on hears that its share ended on the server thread, after the change that ended it and after start.
    static final class HeldFeed implements LiveFeed {
        private final LiveFeed feed;

        HeldFeed(LiveFeed feed) {
            this.feed = feed;
        }

        @Override
        public byte[] poll() {
            return feed.poll();
        }

        @Override
        public boolean wentQuiet(long nanoTime) {
            return feed.wentQuiet(nanoTime);
        }

        @Override
        public void rejoin() {
            feed.rejoin();
        }

        @Override
        public void ended(LiveEnd reason) {
            ReceiverHooks.later(() -> {
                try {
                    feed.ended(reason);
                } catch (Throwable t) {
                    LoggerFactory.getLogger("Soundstage")
                            .warn("A share's add-on failed when told the share ended: {}", t.toString());
                }
            });
        }
    }
}
