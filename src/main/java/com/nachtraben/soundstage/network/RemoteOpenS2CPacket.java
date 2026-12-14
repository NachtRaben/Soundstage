package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record RemoteOpenS2CPacket(BlockPos receiverPos) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, RemoteOpenS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "remote_open_s2c", RemoteOpenS2CPacket::write, RemoteOpenS2CPacket::read);

    private static RemoteOpenS2CPacket read(FriendlyByteBuf buf) {
        return new RemoteOpenS2CPacket(buf.readBlockPos());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
