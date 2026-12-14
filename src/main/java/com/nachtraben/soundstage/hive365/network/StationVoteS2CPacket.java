package com.nachtraben.soundstage.hive365.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.network.PacketText;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// How the station answered a vote the server sent for this player, so the button shows it.
public record StationVoteS2CPacket(String stationId, StationVote vote, VoteOutcome outcome)
        implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, StationVoteS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "station_vote_s2c",
                    StationVoteS2CPacket::write, StationVoteS2CPacket::read);

    private static StationVoteS2CPacket read(FriendlyByteBuf buf) {
        String id = buf.readUtf(FeaturedStations.MAX_ID);
        StationVote vote = Bounded.of(buf.readByte(), StationVote.class);
        return new StationVoteS2CPacket(id, vote, Bounded.of(buf.readByte(), VoteOutcome.class));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeUtf(PacketText.clip(stationId, FeaturedStations.MAX_ID), FeaturedStations.MAX_ID);
        buf.writeByte(vote.ordinal());
        buf.writeByte(outcome.ordinal());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
