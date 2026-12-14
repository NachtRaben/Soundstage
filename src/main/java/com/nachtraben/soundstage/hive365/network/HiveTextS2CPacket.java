package com.nachtraben.soundstage.hive365.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.TextRequest;
import com.nachtraben.soundstage.core.hive365.VoteOutcome;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// How the station answered a request or shoutout the server sent for this player; never the text.
public record HiveTextS2CPacket(String stationId, TextRequest.Form form, VoteOutcome outcome)
        implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, HiveTextS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "hive365_text_s2c", HiveTextS2CPacket::write, HiveTextS2CPacket::read);

    private static HiveTextS2CPacket read(FriendlyByteBuf buf) {
        String id = buf.readUtf(FeaturedStations.MAX_ID);
        TextRequest.Form form = Bounded.of(buf.readByte(), TextRequest.Form.class);
        return new HiveTextS2CPacket(id, form, Bounded.of(buf.readByte(), VoteOutcome.class));
    }

    private void write(FriendlyByteBuf buf) {
        String id = stationId.length() > FeaturedStations.MAX_ID ? stationId.substring(0, FeaturedStations.MAX_ID)
                : stationId;
        buf.writeUtf(id, FeaturedStations.MAX_ID);
        buf.writeByte(form.ordinal());
        buf.writeByte(outcome.ordinal());
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
