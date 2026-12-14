package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;


public class AudioPacket implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, AudioPacket> PAYLOAD = Payload.of(SoundstageInit.MODID, "audio_packet",
            AudioPacket::write, AudioPacket::new);

    public record SurroundBlock(byte[] flFr, byte[] clfe, byte[] slSr) {
    }

    public enum Stream { SERVER, SHARE }

    public record ClientMastering(int volume, boolean levelling) {
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }

    public final BlockPos receiverPos;
    // The member table the receiver's speaker settings were last sent for; the settings always arrive first.
    public final long revision;
    public final long sequenceNumber;
    public final byte[] opusData;

    public final SurroundBlock surround;

    public final boolean resumedAfterGap;

    public final Stream stream;

    public final ClientMastering mastering;

    public final int crossoverHz;

    public final boolean flush;

    public static final long RESUME_GAP_NANOS = StreamSyncState.RESUME_GAP_NANOS;

    public final long timecodeMillis;

    public AudioPacket(BlockPos receiverPos, long revision,
                       long sequenceNumber, byte[] opusData, boolean resumedAfterGap, long timecodeMillis,
                       SurroundBlock surround, Stream stream, ClientMastering mastering, int crossoverHz) {
        this(receiverPos, revision, sequenceNumber, opusData, resumedAfterGap, timecodeMillis,
                surround, stream, mastering, crossoverHz, false);
    }

    public AudioPacket(BlockPos receiverPos, long revision,
                       long sequenceNumber, byte[] opusData, boolean resumedAfterGap, long timecodeMillis,
                       SurroundBlock surround, Stream stream, ClientMastering mastering, int crossoverHz,
                       boolean flush) {
        this.flush = flush;
        this.receiverPos = receiverPos;
        this.revision = revision;
        this.sequenceNumber = sequenceNumber;
        this.opusData = opusData;
        this.resumedAfterGap = resumedAfterGap;
        this.timecodeMillis = timecodeMillis;
        this.surround = surround;
        this.stream = stream == null ? Stream.SERVER : stream;
        this.mastering = mastering;
        this.crossoverHz = SpeakerCrossovers.orDefault(crossoverHz);
    }

    public AudioPacket(FriendlyByteBuf buf) {
        this.receiverPos = buf.readBlockPos();
        this.revision = buf.readLong();
        this.sequenceNumber = buf.readLong();
        this.opusData = buf.readByteArray(OpusCodec.MAX_PACKET_SIZE);
        this.resumedAfterGap = buf.readBoolean();
        this.timecodeMillis = buf.readLong();
        if (buf.readBoolean()) {
            byte[] flFr = buf.readByteArray(OpusCodec.MAX_PACKET_SIZE);
            byte[] clfe = buf.readByteArray(OpusCodec.MAX_PACKET_SIZE);
            byte[] slSr = buf.readByteArray(OpusCodec.MAX_PACKET_SIZE);
            this.surround = new SurroundBlock(flFr, clfe, slSr);
        } else {
            this.surround = null;
        }
        this.stream = Bounded.of(buf.readUnsignedByte(), Stream.class);
        if (buf.readBoolean()) {
            int volume = buf.readUnsignedByte();
            if (volume > Mastering.MAX_VOLUME) {
                throw new DecoderException("Audio packet asks for volume " + volume);
            }
            this.mastering = new ClientMastering(volume, buf.readBoolean());
        } else {
            this.mastering = null;
        }
        this.crossoverHz = SpeakerCrossovers.orDefault(buf.readUnsignedByte());
        this.flush = buf.readBoolean();
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeLong(revision);
        buf.writeLong(sequenceNumber);
        buf.writeByteArray(opusData);
        buf.writeBoolean(resumedAfterGap);
        buf.writeLong(timecodeMillis);
        if (surround != null) {
            buf.writeBoolean(true);
            buf.writeByteArray(surround.flFr());
            buf.writeByteArray(surround.clfe());
            buf.writeByteArray(surround.slSr());
        } else {
            buf.writeBoolean(false);
        }
        buf.writeByte(stream.ordinal());
        if (mastering != null) {
            buf.writeBoolean(true);
            buf.writeByte(Math.max(0, Math.min(Mastering.MAX_VOLUME, mastering.volume())));
            buf.writeBoolean(mastering.levelling());
        } else {
            buf.writeBoolean(false);
        }
        buf.writeByte(crossoverHz);
        buf.writeBoolean(flush);
    }
}
