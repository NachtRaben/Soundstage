package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class DisplayUnlinkC2SPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, DisplayUnlinkC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "display_unlink_c2s",
                    DisplayUnlinkC2SPacket::write, DisplayUnlinkC2SPacket::new);

    public final BlockPos pos;

    public DisplayUnlinkC2SPacket(BlockPos pos) {
        this.pos = pos;
    }

    public DisplayUnlinkC2SPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
