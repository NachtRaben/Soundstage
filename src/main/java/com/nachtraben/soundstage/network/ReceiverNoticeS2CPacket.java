package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

// A short line for the open receiver page about this receiver: text is an encoded PlayerText, never a client's words.
// undo names the queue change the page may offer to take back; answers, the page's own request this line answers; or 0.
public record ReceiverNoticeS2CPacket(BlockPos receiverPos, Severity severity, String text, long undo, long answers)
        implements CustomPacketPayload {

    public enum Severity {
        WARNING,
        REFUSED,
        INFO
    }

    public static final int MAX_TEXT = 256;

    public static final Payload<FriendlyByteBuf, ReceiverNoticeS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "receiver_notice_s2c",
                    ReceiverNoticeS2CPacket::write, ReceiverNoticeS2CPacket::read);

    public ReceiverNoticeS2CPacket {
        text = PacketText.clip(text, MAX_TEXT);
    }

    public ReceiverNoticeS2CPacket(BlockPos receiverPos, Severity severity, String text) {
        this(receiverPos, severity, text, 0, 0);
    }

    private static ReceiverNoticeS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        Severity severity = Bounded.of(buf.readByte(), Severity.class);
        return new ReceiverNoticeS2CPacket(pos, severity, buf.readUtf(MAX_TEXT), buf.readVarLong(), buf.readVarLong());
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(severity.ordinal());
        buf.writeUtf(text, MAX_TEXT);
        buf.writeVarLong(undo);
        buf.writeVarLong(answers);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
