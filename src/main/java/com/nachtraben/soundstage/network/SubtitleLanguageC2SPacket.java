package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.audio.video.SubtitleLanguages;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record SubtitleLanguageC2SPacket(String language) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SubtitleLanguageC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "subtitle_language_c2s",
                    SubtitleLanguageC2SPacket::write, SubtitleLanguageC2SPacket::read);

    private static SubtitleLanguageC2SPacket read(FriendlyByteBuf buf) {
        return new SubtitleLanguageC2SPacket(buf.readUtf(SubtitleLanguages.MAX_LENGTH));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeUtf(PacketText.clip(language, SubtitleLanguages.MAX_LENGTH), SubtitleLanguages.MAX_LENGTH);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
