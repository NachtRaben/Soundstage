package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.Watching;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record VideoWatchC2SPacket(BlockPos receiverPos, Watching state) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoWatchC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_watch_c2s", VideoWatchC2SPacket::write, VideoWatchC2SPacket::read);

    private static VideoWatchC2SPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        return new VideoWatchC2SPacket(pos, Bounded.of(buf.readByte(), Watching.class));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(state.ordinal());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
