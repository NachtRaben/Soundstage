package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class SpeakerControlC2SPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SpeakerControlC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "speaker_control_c2s",
                    SpeakerControlC2SPacket::write, SpeakerControlC2SPacket::new);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }

    public enum Action {
        PLAY_PAUSE,
        SKIP,
        SET_VOLUME,
        QUEUE,
        REQUEST_SYNC,
        CLOSE_SYNC,
        STOP,
        TOGGLE_LOOP,
        TOGGLE_SHUFFLE,
        TOGGLE_LOCK,
        SEEK,
        TOGGLE_PICTURE,
        TOGGLE_LEVELLING,
        CHOOSE_AUDIO,
        SET_CROSSOVER,
        QUEUE_FOUND
    }

    public static final int MAX_STRING_LENGTH = 4096;
    // Where a QUEUE puts its track, in intData's low bits; the pages name them without loading the server's classes.
    public static final int PLACE_END = 0;
    public static final int PLACE_NEXT = 1;
    public static final int PLACE_NOW = 2;
    public static final int PLACE_MASK = 3;

    public final BlockPos pos;
    public final Action action;
    public final String stringData;
    public final int intData;
    public final long longData;

    public SpeakerControlC2SPacket(BlockPos pos, Action action) {
        this(pos, action, "", 0, 0L);
    }

    public SpeakerControlC2SPacket(BlockPos pos, Action action, String stringData, int intData) {
        this(pos, action, stringData, intData, 0L);
    }

    public SpeakerControlC2SPacket(BlockPos pos, Action action, String stringData, int intData, long longData) {
        this.pos = pos;
        this.action = action;
        this.stringData = stringData;
        this.intData = intData;
        this.longData = longData;
    }

    public SpeakerControlC2SPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        this.action = Bounded.readEnum(buf, Action.class);
        this.stringData = buf.readUtf(MAX_STRING_LENGTH);
        this.intData = buf.readInt();
        this.longData = buf.readLong();
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeEnum(action);
        buf.writeUtf(stringData, MAX_STRING_LENGTH);
        buf.writeInt(intData);
        buf.writeLong(longData);
    }
}
