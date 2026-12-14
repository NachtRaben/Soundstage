package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record VideoServerStatsRequestC2SPacket(BlockPos pos, boolean open) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoServerStatsRequestC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_server_stats_request_c2s",
                    VideoServerStatsRequestC2SPacket::write, VideoServerStatsRequestC2SPacket::read);

    private static VideoServerStatsRequestC2SPacket read(FriendlyByteBuf buf) {
        return new VideoServerStatsRequestC2SPacket(buf.readBlockPos(), buf.readBoolean());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(open);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
