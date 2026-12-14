package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public class SpeakerSettingC2SPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SpeakerSettingC2SPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "speaker_setting_c2s",
                    SpeakerSettingC2SPacket::write, SpeakerSettingC2SPacket::new);

    public enum Setting {
        AIM,
        DELAY,
        VOLUME,
        GRILLE,
        CHANNEL,
        MOUNT,
        MIRROR
    }

    public final BlockPos pos;
    public final Setting setting;
    public final float a;
    public final float b;

    public SpeakerSettingC2SPacket(BlockPos pos, Setting setting, float a, float b) {
        this.pos = pos;
        this.setting = setting;
        this.a = a;
        this.b = b;
    }

    public static SpeakerSettingC2SPacket aim(BlockPos pos, float pitch, float yaw) {
        return new SpeakerSettingC2SPacket(pos, Setting.AIM, pitch, yaw);
    }

    public static SpeakerSettingC2SPacket of(BlockPos pos, Setting setting, int value) {
        return new SpeakerSettingC2SPacket(pos, setting, value, 0f);
    }

    public SpeakerSettingC2SPacket(FriendlyByteBuf buf) {
        this.pos = buf.readBlockPos();
        this.setting = Bounded.readEnum(buf, Setting.class);
        this.a = buf.readFloat();
        this.b = buf.readFloat();
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeEnum(setting);
        buf.writeFloat(a);
        buf.writeFloat(b);
    }

    public int intValue() {
        return Float.isFinite(a) ? Math.round(a) : 0;
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
