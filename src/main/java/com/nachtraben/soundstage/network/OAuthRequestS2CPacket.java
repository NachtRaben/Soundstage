package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.OAuthPrompt;
import dev.armadeus.armalib.platform.network.Payload;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

@Getter
@RequiredArgsConstructor
public class OAuthRequestS2CPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, OAuthRequestS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "oauth_request",
                    OAuthRequestS2CPacket::toBytes, OAuthRequestS2CPacket::new);

    public final String verificationUrl;
    public final String userCode;

    public OAuthRequestS2CPacket(FriendlyByteBuf buf) {
        this.verificationUrl = buf.readUtf(OAuthPrompt.MAX_ADDRESS);
        this.userCode = buf.readUtf(OAuthPrompt.MAX_CODE);
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeUtf(verificationUrl, OAuthPrompt.MAX_ADDRESS);
        buf.writeUtf(userCode, OAuthPrompt.MAX_CODE);
    }

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
