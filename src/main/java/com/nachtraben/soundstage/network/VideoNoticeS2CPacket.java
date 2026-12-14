package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// Tells one viewer why the server sends it none of a receiver's pictures, as only that viewer is affected.
public record VideoNoticeS2CPacket(BlockPos receiverPos, Notice notice) implements CustomPacketPayload {

    public enum Notice {
        NONE,
        VIEWER_NETWORK,
        SERVER_NETWORK,
        // The game reported it can't decode the picture being sent, so the server sends it none.
        NOT_DECODED
    }

    public static final Payload<FriendlyByteBuf, VideoNoticeS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_notice_s2c",
                    VideoNoticeS2CPacket::write, VideoNoticeS2CPacket::read);

    private static VideoNoticeS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        return new VideoNoticeS2CPacket(pos, Bounded.of(buf.readByte(), Notice.class));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(notice.ordinal());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
