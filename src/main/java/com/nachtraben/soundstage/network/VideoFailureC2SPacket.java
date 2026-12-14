package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record VideoFailureC2SPacket(BlockPos receiverPos, int generation, String reason)
        implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoFailureC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_failure_c2s",
                    VideoFailureC2SPacket::write, VideoFailureC2SPacket::read);

    public static final int MAX_REASON = 200;

    private static VideoFailureC2SPacket read(FriendlyByteBuf buf) {
        return new VideoFailureC2SPacket(buf.readBlockPos(), buf.readInt(), buf.readUtf(MAX_REASON));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeInt(generation);
        buf.writeUtf(reason.length() > MAX_REASON ? reason.substring(0, MAX_REASON) : reason, MAX_REASON);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
