package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A random marker sent behind a viewer's pictures; its echo says the viewer's game has read everything before it.
public record VideoMarkS2CPacket(long marker) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoMarkS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_mark_s2c", VideoMarkS2CPacket::write, VideoMarkS2CPacket::read);

    private static VideoMarkS2CPacket read(FriendlyByteBuf buf) {
        return new VideoMarkS2CPacket(buf.readLong());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeLong(marker);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
