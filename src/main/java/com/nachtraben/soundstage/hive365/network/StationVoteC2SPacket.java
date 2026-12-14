package com.nachtraben.soundstage.hive365.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationVote;
import com.nachtraben.soundstage.network.PacketText;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A vote pressed on a display, sent to a server that votes for its players under its own name.
public record StationVoteC2SPacket(BlockPos screenPos, String stationId, StationVote vote)
        implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, StationVoteC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "station_vote_c2s",
                    StationVoteC2SPacket::write, StationVoteC2SPacket::read);

    private static StationVoteC2SPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        String id = buf.readUtf(FeaturedStations.MAX_ID);
        return new StationVoteC2SPacket(pos, id, Bounded.of(buf.readByte(), StationVote.class));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(screenPos);
        buf.writeUtf(PacketText.clip(stationId, FeaturedStations.MAX_ID), FeaturedStations.MAX_ID);
        buf.writeByte(vote.ordinal());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
