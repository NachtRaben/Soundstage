package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.RelayedArtwork;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class ArtworkRequestC2SPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, ArtworkRequestC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "artwork_request_c2s",
                    ArtworkRequestC2SPacket::write, ArtworkRequestC2SPacket::new);

    public final String token;
    public final boolean large;

    public ArtworkRequestC2SPacket(String token, boolean large) {
        this.token = token;
        this.large = large;
    }

    public ArtworkRequestC2SPacket(FriendlyByteBuf buf) {
        this.token = buf.readUtf(RelayedArtwork.TOKEN_LENGTH);
        this.large = buf.readBoolean();
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(token, RelayedArtwork.TOKEN_LENGTH);
        buf.writeBoolean(large);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
