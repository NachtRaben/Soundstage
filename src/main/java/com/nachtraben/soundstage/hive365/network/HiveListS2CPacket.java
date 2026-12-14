package com.nachtraben.soundstage.hive365.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.HiveLists;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// One of a station's lists, sent when it changed; the client refuses a part over the lists' own bounds.
public record HiveListS2CPacket(String stationId, HiveLists.Part part, byte[] data) implements CustomPacketPayload {
    private static final int MAX_ID = 32;

    public static final Payload<FriendlyByteBuf, HiveListS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "hive365_list_s2c", HiveListS2CPacket::write, HiveListS2CPacket::read);

    private static HiveListS2CPacket read(FriendlyByteBuf buf) {
        String id = buf.readUtf(MAX_ID);
        HiveLists.Part part = Bounded.of(buf.readByte(), HiveLists.Part.class);
        return new HiveListS2CPacket(id, part, buf.readByteArray(HiveLists.MAX_PART_BYTES));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeUtf(stationId.length() > MAX_ID ? stationId.substring(0, MAX_ID) : stationId, MAX_ID);
        buf.writeByte(part.ordinal());
        buf.writeByteArray(data);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
