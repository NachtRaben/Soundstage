package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record SubtitleChoiceC2SPacket(BlockPos pos, String choice) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SubtitleChoiceC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "subtitle_choice_c2s",
                    SubtitleChoiceC2SPacket::write, SubtitleChoiceC2SPacket::read);

    private static SubtitleChoiceC2SPacket read(FriendlyByteBuf buf) {
        return new SubtitleChoiceC2SPacket(buf.readBlockPos(), buf.readUtf(SubtitleOptionsS2CPacket.MAX_KEY));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeUtf(choice, SubtitleOptionsS2CPacket.MAX_KEY);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
