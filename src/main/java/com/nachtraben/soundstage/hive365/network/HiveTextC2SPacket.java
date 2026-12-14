package com.nachtraben.soundstage.hive365.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.TextRequest;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A song request or shoutout pressed on a display, for a server that sends them for its players under its own name.
// A shoutout's message rides in first; a request's artist and title in first and second.
public record HiveTextC2SPacket(BlockPos screenPos, String stationId, TextRequest.Form form, String first,
                                String second) implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, HiveTextC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "hive365_text_c2s", HiveTextC2SPacket::write, HiveTextC2SPacket::read);

    private static HiveTextC2SPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        String id = buf.readUtf(FeaturedStations.MAX_ID);
        TextRequest.Form form = Bounded.of(buf.readByte(), TextRequest.Form.class);
        int max = form == TextRequest.Form.SHOUTOUT ? TextRequest.MAX_MESSAGE : TextRequest.MAX_FIELD;
        String first = buf.readUtf(max);
        String second = buf.readUtf(TextRequest.MAX_FIELD);
        return new HiveTextC2SPacket(pos, id, form, first, second);
    }

    private void write(FriendlyByteBuf buf) {
        int max = form == TextRequest.Form.SHOUTOUT ? TextRequest.MAX_MESSAGE : TextRequest.MAX_FIELD;
        buf.writeBlockPos(screenPos);
        buf.writeUtf(clip(stationId, FeaturedStations.MAX_ID), FeaturedStations.MAX_ID);
        buf.writeByte(form.ordinal());
        buf.writeUtf(clip(TextRequest.clean(first, max), max), max);
        int field = TextRequest.MAX_FIELD;
        buf.writeUtf(clip(TextRequest.clean(second, field), field), field);
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
