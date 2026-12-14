package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.hive365.FeaturedStation;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.TextRequest;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.core.hive365.VoteSender;
import com.nachtraben.soundstage.hive365.network.HiveTextC2SPacket;
import com.nachtraben.soundstage.hive365.network.HiveTextS2CPacket;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

// Requests and shoutouts sent for players under the server's Hive365 key. The server checks it all: text cleaned, a
// player near a display playing the station, a DJ live, and no more than the station takes from one name.
public final class ServerRequests {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final VoteSender SENDER = new VoteSender("Soundstage-Server-Request");
    // Server thread only.
    private static final Map<UUID, Map<TextRequest.Form, Long>> COOLDOWN = new HashMap<>();

    private ServerRequests() {
    }

    public static void handle(ServerPlayer player, HiveTextC2SPacket packet) {
        TextRequest.Form form = packet.form();
        String server = ServerVotes.serverName();
        long now = System.currentTimeMillis();
        COOLDOWN.values().removeIf(waits -> waits.values().stream().allMatch(until -> until <= now));
        Map<TextRequest.Form, Long> mine = COOLDOWN.computeIfAbsent(player.getUUID(),
                id -> new EnumMap<>(TextRequest.Form.class));
        if (server.isEmpty()) {
            answer(player, packet, VoteOutcome.REFUSED);
            return;
        }
        if (mine.getOrDefault(form, 0L) > now) {
            answer(player, packet, VoteOutcome.COUNTED);
            return;
        }
        String lane = player.getUUID() + "|" + form;
        if (SENDER.inFlight(lane)) return;
        FeaturedStation station = ServerVotes.showing(player, packet.screenPos(), packet.stationId());
        StationNowPlaying np = station == null ? null : StationFeeds.last(station);
        TextRequest request = np == null || !np.live() ? null : TextRequest.keyed(station, form,
                VoteRequest.attributed(player.getScoreboardName(), server), SoundstageConfig.get().hive365Key(),
                packet.first(), packet.second());
        if (request == null) {
            answer(player, packet, VoteOutcome.REFUSED);
            return;
        }
        CompletableFuture<VoteOutcome> sent = SENDER.send(lane, lane, request);
        if (sent == null) return;
        MinecraftServer host = Players.level(player).getServer();
        String account = player.getScoreboardName();
        UUID id = player.getUUID();
        sent.thenAccept(outcome -> host.execute(() -> {
            if (outcome.cast()) {
                COOLDOWN.computeIfAbsent(id, key -> new EnumMap<>(TextRequest.Form.class))
                        .put(form, System.currentTimeMillis() + TextRequest.COOLDOWN_MILLIS);
            }
            LOGGER.info("{}'s {} to {} came back {}", account, form.name().toLowerCase(Locale.ROOT),
                    station.name(), outcome);
            if (!player.hasDisconnected()) answer(player, packet, outcome);
        }));
    }

    // Leaving keeps a wait that is still running, so rejoining does not reset the five minutes.
    public static void forget(UUID player) {
        long now = System.currentTimeMillis();
        Map<TextRequest.Form, Long> waits = COOLDOWN.get(player);
        if (waits != null && waits.values().stream().allMatch(until -> until <= now)) COOLDOWN.remove(player);
    }

    private static void answer(ServerPlayer player, HiveTextC2SPacket packet, VoteOutcome outcome) {
        Network.sendToPlayer(player, new HiveTextS2CPacket(packet.stationId(), packet.form(), outcome));
    }
}
