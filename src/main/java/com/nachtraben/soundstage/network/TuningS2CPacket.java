package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.acoustics.data.Tuning;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// The server's sound model: which slot plays, the sky, both slots' sets as text when they changed (else null), whether
// the playing set is the saved one, whether to open the tuning page, and a refusal for that operator alone.
public record TuningS2CPacket(int serial, int active, ForcedSky sky, boolean open, String slotA, String slotB,
                              boolean saved, String notice) implements CustomPacketPayload {
    public static final int MAX_NOTICE = 512;
    public static final Payload<FriendlyByteBuf, TuningS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "tuning_s2c", TuningS2CPacket::write, TuningS2CPacket::read);

    public TuningS2CPacket {
        active = active == 1 ? 1 : 0;
        notice = notice == null ? "" : notice;
    }

    public boolean hasSlots() {
        return slotA != null && slotB != null;
    }

    private static TuningS2CPacket read(FriendlyByteBuf buf) {
        int serial = buf.readVarInt();
        int active = buf.readVarInt();
        ForcedSky sky = Bounded.readEnum(buf, ForcedSky.class);
        boolean open = buf.readBoolean();
        String a = null;
        String b = null;
        if (buf.readBoolean()) {
            a = buf.readUtf(Tuning.MAX_CHARS);
            b = buf.readUtf(Tuning.MAX_CHARS);
        }
        boolean saved = buf.readBoolean();
        return new TuningS2CPacket(serial, active, sky, open, a, b, saved, buf.readUtf(MAX_NOTICE));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(serial);
        buf.writeVarInt(active);
        buf.writeEnum(sky);
        buf.writeBoolean(open);
        buf.writeBoolean(hasSlots());
        if (hasSlots()) {
            buf.writeUtf(slotA, Tuning.MAX_CHARS);
            buf.writeUtf(slotB, Tuning.MAX_CHARS);
        }
        buf.writeBoolean(saved);
        buf.writeUtf(notice.length() > MAX_NOTICE ? notice.substring(0, MAX_NOTICE) : notice, MAX_NOTICE);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
