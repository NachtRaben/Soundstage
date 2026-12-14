package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoCodec;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.EnumMap;
import java.util.Map;

public record VideoCapabilitiesC2SPacket(VideoCapabilities capabilities) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, VideoCapabilitiesC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "video_capabilities_c2s",
                    VideoCapabilitiesC2SPacket::write, VideoCapabilitiesC2SPacket::read);

    private static final int MAX_CODECS = 16;
    // Far above any decoder: 8192 x 8192 at 240 pictures a second.
    private static final long MAX_PIXELS_PER_SECOND = 8192L * 8192 * 240;

    private static VideoCapabilitiesC2SPacket read(FriendlyByteBuf buf) {
        int version = buf.readVarInt();
        int count = Bounded.count(buf, MAX_CODECS, "video codecs");
        Map<VideoCodec, VideoCapabilities.Support> codecs = new EnumMap<>(VideoCodec.class);
        for (int i = 0; i < count; i++) {
            int ordinal = buf.readByte();
            boolean decodes = buf.readBoolean();
            int width = Math.min(Math.max(0, buf.readVarInt()), VideoCapabilities.MAX_SIDE);
            int height = Math.min(Math.max(0, buf.readVarInt()), VideoCapabilities.MAX_SIDE);
            boolean tenBit = buf.readBoolean();
            boolean hdr = buf.readBoolean();
            long smooth = Math.min(Math.max(0, buf.readVarLong()), MAX_PIXELS_PER_SECOND);
            VideoCodec[] all = VideoCodec.values();
            if (ordinal >= 0 && ordinal < all.length) {
                codecs.put(all[ordinal], new VideoCapabilities.Support(decodes, width, height, tenBit, hdr, smooth));
            }
        }
        return new VideoCapabilitiesC2SPacket(new VideoCapabilities(version, codecs));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(capabilities.version());
        buf.writeVarInt(capabilities.codecs().size());
        for (Map.Entry<VideoCodec, VideoCapabilities.Support> entry : capabilities.codecs().entrySet()) {
            VideoCapabilities.Support support = entry.getValue();
            buf.writeByte(entry.getKey().ordinal());
            buf.writeBoolean(support.decodes());
            buf.writeVarInt(support.maxWidth());
            buf.writeVarInt(support.maxHeight());
            buf.writeBoolean(support.tenBit());
            buf.writeBoolean(support.hdr());
            buf.writeVarLong(support.smoothPixelsPerSecond());
        }
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
