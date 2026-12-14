package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.listen.Fetcher;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A receiver this player hears plays an item each listener fetches, named by its key ("" for none now), with the member
// table revision its speaker settings were sent for, the receiver's volume, levelling and crossover.
public record ListenS2CPacket(BlockPos receiverPos, String key, long revision, int volume, boolean levelling,
                              int crossoverHz) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, ListenS2CPacket> PAYLOAD = Payload.of(SoundstageInit.MODID,
            "listen_s2c", ListenS2CPacket::write, ListenS2CPacket::read);

    public static ListenS2CPacket none(BlockPos receiverPos) {
        return new ListenS2CPacket(receiverPos, "", 0L, 0, false, SpeakerCrossovers.DEFAULT_HZ);
    }

    public boolean names() {
        return !key.isEmpty();
    }

    private static ListenS2CPacket read(FriendlyByteBuf buf) {
        BlockPos receiver = buf.readBlockPos();
        String key = buf.readUtf(Fetcher.MAX_KEY);
        long revision = buf.readLong();
        int volume = buf.readUnsignedByte();
        if (volume > Mastering.MAX_VOLUME) throw new DecoderException("Listen packet asks for volume " + volume);
        boolean levelling = buf.readBoolean();
        int crossover = SpeakerCrossovers.orDefault(buf.readUnsignedByte());
        return new ListenS2CPacket(receiver, key, revision, volume, levelling, crossover);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeUtf(key, Fetcher.MAX_KEY);
        buf.writeLong(revision);
        buf.writeByte(Math.max(0, Math.min(Mastering.MAX_VOLUME, volume)));
        buf.writeBoolean(levelling);
        buf.writeByte(crossoverHz);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
