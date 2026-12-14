package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.PlayState;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// What a receiver is doing, for its displays: heldMillis is a seek's target while its sound is awaited, else -1.
public record PlayStateS2CPacket(BlockPos receiverPos, PlayState state,
        long heldMillis) implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, PlayStateS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "play_state_s2c",
                    PlayStateS2CPacket::write, PlayStateS2CPacket::read);

    private static PlayStateS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        PlayState state = PlayState.byId(buf.readByte());
        return new PlayStateS2CPacket(pos, state, Math.max(-1, buf.readLong()));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(state.ordinal());
        buf.writeLong(heldMillis);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
