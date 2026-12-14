package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.Mastering;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public record PortableCarrierS2CPacket(BlockPos virtualPos, int entityId, boolean heldInHand, boolean active,
                                       boolean playing, int volume, int loopMode, boolean shuffle, boolean levelling,
                                       boolean locked, @Nullable UUID owner)
        implements CustomPacketPayload {

    public static final int MAX_LOOP_MODE = 2;

    public static final Payload<FriendlyByteBuf, PortableCarrierS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "portable_carrier_s2c",
                    PortableCarrierS2CPacket::write, PortableCarrierS2CPacket::read);

    public static PortableCarrierS2CPacket ended(BlockPos virtualPos) {
        return new PortableCarrierS2CPacket(virtualPos, -1, false, false, false, 0, 0, false, false, false, null);
    }

    private static PortableCarrierS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int entityId = buf.readVarInt();
        boolean held = buf.readBoolean();
        boolean active = buf.readBoolean();
        boolean playing = buf.readBoolean();
        int volume = buf.readVarInt();
        if (volume < 0 || volume > Mastering.MAX_VOLUME) {
            throw new DecoderException("Portable carrier packet asks for volume " + volume);
        }
        int loopMode = buf.readVarInt();
        if (loopMode < 0 || loopMode > MAX_LOOP_MODE) {
            throw new DecoderException("Portable carrier packet asks for loop mode " + loopMode);
        }
        boolean shuffle = buf.readBoolean();
        boolean levelling = buf.readBoolean();
        boolean locked = buf.readBoolean();
        UUID owner = buf.readBoolean() ? buf.readUUID() : null;
        return new PortableCarrierS2CPacket(pos, entityId, held, active, playing, volume, loopMode, shuffle,
                levelling, locked, owner);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(virtualPos);
        buf.writeVarInt(entityId);
        buf.writeBoolean(heldInHand);
        buf.writeBoolean(active);
        buf.writeBoolean(playing);
        buf.writeVarInt(Math.max(0, Math.min(Mastering.MAX_VOLUME, volume)));
        buf.writeVarInt(Math.max(0, Math.min(MAX_LOOP_MODE, loopMode)));
        buf.writeBoolean(shuffle);
        buf.writeBoolean(levelling);
        buf.writeBoolean(locked);
        buf.writeBoolean(owner != null);
        if (owner != null) buf.writeUUID(owner);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
