package com.nachtraben.soundstage.hive365.client;

import com.nachtraben.soundstage.hive365.network.HiveTextS2CPacket;
import com.nachtraben.soundstage.hive365.network.StationVoteS2CPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;

// The client half of the Hive365 extension's registration.
public final class Hive365Client {
    private Hive365Client() {
    }

    public static void init() {
        HiveListsClient.register();
        ClientNetwork.handle(HiveTextS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> HiveRequests.answered(payload.stationId(), payload.form(), payload.outcome())));
        ClientNetwork.handle(StationVoteS2CPacket.PAYLOAD, (payload, context) ->
                context.queue(() -> StationVotes.answered(payload.stationId(), payload.vote(), payload.outcome())));
    }

    public static void clear() {
        StationVotes.clear();
        HiveRequests.clear();
        HiveTvState.clear();
        StationButtons.clear();
    }
}
