package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Payload;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

@Getter
@RequiredArgsConstructor
public class NowPlayingS2CPacket implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, NowPlayingS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "now_playing", NowPlayingS2CPacket::toBytes, NowPlayingS2CPacket::new);

    private static final int MAX_TEXT = 256;

    public final BlockPos receiverPos;
    public final String title;
    public final String artist;
    public final String artworkUrl;

    public NowPlayingS2CPacket(FriendlyByteBuf buf) {
        this.receiverPos = buf.readBlockPos();
        this.title = buf.readUtf(MAX_TEXT);
        this.artist = buf.readUtf(MAX_TEXT);
        this.artworkUrl = buf.readUtf(MAX_TEXT);
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeUtf(PacketText.clip(title, MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(artist, MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.address(artworkUrl, MAX_TEXT), MAX_TEXT);
    }

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
