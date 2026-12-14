package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.RelayedArtwork;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class ArtworkS2CPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, ArtworkS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "artwork_s2c", ArtworkS2CPacket::write, ArtworkS2CPacket::new);

    public final String token;
    public final boolean large;
    public final byte[] png;
    public final boolean later;

    public ArtworkS2CPacket(String token, boolean large, byte[] png) {
        this(token, large, png, false);
    }

    private ArtworkS2CPacket(String token, boolean large, byte[] png, boolean later) {
        this.token = token;
        this.large = large;
        this.png = png == null ? new byte[0] : png;
        this.later = later;
    }

    // The server is answering too many of this player's requests at once: it asks for this one again later.
    public static ArtworkS2CPacket later(String token, boolean large) {
        return new ArtworkS2CPacket(token, large, null, true);
    }

    public ArtworkS2CPacket(FriendlyByteBuf buf) {
        this.token = buf.readUtf(RelayedArtwork.TOKEN_LENGTH);
        this.large = buf.readBoolean();
        this.later = buf.readBoolean();
        int size = buf.readVarInt();
        if (size < 0 || size > RelayedArtwork.MAX_ENCODED_BYTES) {
            throw new DecoderException("Artwork of " + size + " bytes is larger than a picture may be");
        }
        this.png = new byte[size];
        buf.readBytes(this.png);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(token, RelayedArtwork.TOKEN_LENGTH);
        buf.writeBoolean(large);
        buf.writeBoolean(later);
        byte[] sent = png.length > RelayedArtwork.MAX_ENCODED_BYTES ? new byte[0] : png;
        buf.writeVarInt(sent.length);
        buf.writeBytes(sent);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
