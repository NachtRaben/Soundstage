package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.core.hive365.VoteSender;
import com.nachtraben.soundstage.hive365.network.StationVoteC2SPacket;
import com.nachtraben.soundstage.hive365.network.StationVoteS2CPacket;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.CompletableFuture;

// Votes this server sends for its players under its Hive365 key, each named with the player's account and the server.
public final class ServerVotes {
    // The pressed block can be a display's far corner from the aimed point, so a little beyond the press reach.
    private static final double RANGE = StationVote.REACH + 2;
    private static final VoteSender SENDER = new VoteSender("Soundstage-Server-Vote");

    private ServerVotes() {
    }

    // Empty unless both the key and the name are set: only then does this server vote for its players.
    public static String serverName() {
        String name = VoteRequest.serverName(SoundstageConfig.get().voteServerName());
        return name.isEmpty() || SoundstageConfig.get().hive365Key().isBlank() ? "" : name;
    }

    public static void handle(ServerPlayer player, StationVoteC2SPacket packet) {
        String server = serverName();
        if (server.isEmpty()) {
            answer(player, packet, VoteOutcome.REFUSED);
            return;
        }
        FeaturedStation station = showing(player, packet.screenPos(), packet.stationId());
        VoteRequest request = station == null ? null : VoteRequest.keyed(station, packet.vote(),
                VoteRequest.attributed(player.getScoreboardName(), server), SoundstageConfig.get().hive365Key());
        String lane = player.getUUID().toString();
        CompletableFuture<VoteOutcome> sent = SENDER.send(lane, lane + "|" + packet.vote(), request);
        // Nothing went out: the display isn't showing that station, or the button was pressed a moment ago.
        if (sent == null) {
            answer(player, packet, VoteOutcome.REFUSED);
            return;
        }
        ServerLevel level = Players.level(player);
        sent.thenAccept(outcome -> level.getServer().execute(() -> {
            if (!player.hasDisconnected()) answer(player, packet, outcome);
        }));
    }

    // The station a display within reach is showing, when it is the one the press names.
    static FeaturedStation showing(ServerPlayer player, BlockPos screenPos, String stationId) {
        Vec3 eye = player.getEyePosition();
        if (eye.distanceToSqr(screenPos.getX() + 0.5, screenPos.getY() + 0.5, screenPos.getZ() + 0.5) > RANGE * RANGE) {
            return null;
        }
        ServerLevel level = Players.level(player);
        if (!(WorldAccess.blockEntityIfLoaded(level, screenPos) instanceof ScreenBlockEntity screen)) return null;
        BlockPos receiverPos = screen.getReceiverPos();
        TrackScheduler scheduler = receiverPos == null ? null : AudioManagerState.scheduler(receiverPos, level);
        FeaturedStation playing = scheduler == null ? null : scheduler.featuredStation();
        return playing != null && playing.id().equals(stationId) ? station(stationId) : null;
    }

    public static FeaturedStation station(String id) {
        return FeaturedStations.byId(id);
    }

    private static void answer(ServerPlayer player, StationVoteC2SPacket packet, VoteOutcome outcome) {
        Network.sendToPlayer(player, new StationVoteS2CPacket(packet.stationId(), packet.vote(), outcome));
    }
}
