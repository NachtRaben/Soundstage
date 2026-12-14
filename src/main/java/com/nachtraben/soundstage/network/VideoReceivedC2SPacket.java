package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A viewer's echo of the newest marker it read from its picture stream.
public record VideoReceivedC2SPacket(long marker) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoReceivedC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_received_c2s", VideoReceivedC2SPacket::write,
                    VideoReceivedC2SPacket::read);

    private static VideoReceivedC2SPacket read(FriendlyByteBuf buf) {
        return new VideoReceivedC2SPacket(buf.readLong());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeLong(marker);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
