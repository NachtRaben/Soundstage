package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.acoustics.data.TuningState;
import com.nachtraben.soundstage.core.acoustics.data.TuningState.Op;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// An operator's change to the sound model held in memory: a key and value, a preset, pasted text, the slot or the sky.
public record TuningC2SPacket(Op op, String key, String value) implements CustomPacketPayload {
    public static final int MAX_KEY = 96;
    public static final Payload<FriendlyByteBuf, TuningC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "tuning_c2s", TuningC2SPacket::write, TuningC2SPacket::read);

    public TuningC2SPacket {
        key = key == null ? "" : key;
        value = value == null ? "" : value;
    }

    private static TuningC2SPacket read(FriendlyByteBuf buf) {
        return new TuningC2SPacket(Bounded.readEnum(buf, Op.class), buf.readUtf(MAX_KEY),
                buf.readUtf(TuningState.MAX_REQUEST));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeEnum(op);
        buf.writeUtf(key, MAX_KEY);
        buf.writeUtf(value, TuningState.MAX_REQUEST);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
