package com.nachtraben.soundstage.hive365;

import com.nachtraben.soundstage.hive365.network.HiveTextC2SPacket;
import com.nachtraben.soundstage.hive365.network.HiveTextS2CPacket;
import com.nachtraben.soundstage.hive365.network.StationVoteC2SPacket;
import com.nachtraben.soundstage.hive365.network.StationVoteS2CPacket;
import com.nachtraben.soundstage.network.ClientBudget;
import dev.armadeus.armalib.core.network.HandlerThread;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.server.level.ServerPlayer;

// The Hive365 station, built in as an extension: what it adds on both sides is registered from here, and what it
// resets at each lifetime's end is in the mod's lifetime lists.
public final class Hive365 {
    private Hive365() {
    }

    public static void init() {
        HiveListsFeed.register();
        Network.playToClient(HiveTextS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToServer(HiveTextC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null && ClientBudget.STATION_REQUESTS.take(player.getUUID(), System.nanoTime())) {
                        ServerRequests.handle(player, payload);
                    }
                }));
        Network.playToClient(StationVoteS2CPacket.PAYLOAD, HandlerThread.MAIN);
        // Taken from the budget before any lookup, so a client sending votes in a loop costs a few a song.
        Network.playToServer(StationVoteC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null && ClientBudget.STATION_REQUESTS.take(player.getUUID(), System.nanoTime())) {
                        ServerVotes.handle(player, payload);
                    }
                }));
    }
}
