package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.speaker.LineArrayHang;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.PcmRing;
import com.nachtraben.soundstage.core.PlayedLevel;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.Aim;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.core.link.MemberTable;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

// A receiver's speakers, volume, its stream's lift over 100% (PlayedLevel's steps), reach limit (0 for none) and table
// revision, sent before the sound and on any change, so a speaker in a chunk not loaded here plays as a loaded one.
public record SpeakerSettingsS2CPacket(BlockPos receiverPos, int volume, int lift, int reachCap, long revision,
                                       List<Speaker> speakers) implements CustomPacketPayload {

    // Yaw and pitch in Aim's steps; a docked soundbar's centre is an offset from its block's centre, in eighths.
    public record Speaker(BlockPos pos, SpeakerAcoustics kind, int trim, ChannelMode channel, int delayFrames,
                          int yawStep, int pitchStep, int hang, boolean docked, int dockX, int dockY, int dockZ,
                          int placement) {
        public static final float DOCK_STEPS_PER_BLOCK = 8.0f;
    }

    // The table's confirmed speakers of a kind this build knows; a member not yet read plays nowhere.
    public static SpeakerSettingsS2CPacket of(BlockPos receiver, int volume, int lift, int reachCap,
                                              MemberTable.Snapshot members) {
        List<Speaker> speakers = new ArrayList<>(members.members().size());
        for (MemberEntry entry : members.members()) {
            SpeakerAcoustics kind = entry.audio() && entry.validated() ? SpeakerAcoustics.named(entry.kind()) : null;
            if (kind == null) continue;
            speakers.add(new Speaker(BlockPos.of(entry.pos()), kind, entry.trim(), entry.channel(),
                    entry.delayFrames(), entry.yawStep(), entry.pitchStep(), entry.hang(), entry.docked(),
                    entry.dockX(), entry.dockY(), entry.dockZ(), entry.placement()));
        }
        return new SpeakerSettingsS2CPacket(receiver, volume, lift, reachCap, members.revision(),
                List.copyOf(speakers));
    }

    // Where a speaker sends its sound from and to, worked out once on the server and cached.
    public record Placement(int yawStep, int pitchStep, int hang, boolean docked, int dockX, int dockY, int dockZ) {
        public static final Placement NORTH = new Placement(0, 0, 1, false, 0, 0, 0);

        public static Placement of(float yaw, float pitch, int hang) {
            return new Placement(Aim.yawStep(yaw), Aim.pitchStep(pitch), clampHang(hang), false, 0, 0, 0);
        }

        public static Placement docked(float yaw, double dx, double dy, double dz) {
            return new Placement(Aim.yawStep(yaw), 0, 1, true, dockStep(dx), dockStep(dy), dockStep(dz));
        }

        private static int dockStep(double blocks) {
            long step = Math.round(blocks * Speaker.DOCK_STEPS_PER_BLOCK);
            return (int) Math.max(Byte.MIN_VALUE, Math.min(Byte.MAX_VALUE, step));
        }
    }

    private static int clampHang(int hang) {
        return Math.max(1, Math.min(LineArrayHang.MAX_HANG, hang));
    }

    // Position, kind, trim, channel, delay, yaw, pitch, flags byte and packed placement int.
    static final int SPEAKER_BYTES = Long.BYTES + 7 + Integer.BYTES;
    private static final int HANG_BITS = 0b11;
    private static final int DOCKED_BIT = 0b100;

    public static final Payload<FriendlyByteBuf, SpeakerSettingsS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "speaker_settings_s2c",
                    SpeakerSettingsS2CPacket::write, SpeakerSettingsS2CPacket::read);

    private static SpeakerSettingsS2CPacket read(FriendlyByteBuf buf) {
        BlockPos receiver = buf.readBlockPos();
        int volume = buf.readUnsignedByte();
        int lift = buf.readUnsignedByte();
        int cap = buf.readUnsignedShort();
        if (volume > Mastering.MAX_VOLUME || lift > PlayedLevel.MAX_STEPS || !ReachLimit.valid(cap)) {
            throw new DecoderException("Speaker settings name volume " + volume + ", lift " + lift + " and reach "
                    + cap);
        }
        long revision = buf.readLong();
        int count = buf.readVarInt();
        if (count < 0 || count > buf.readableBytes() / SPEAKER_BYTES) {
            throw new DecoderException("Speaker settings name " + count + " speakers, more than they hold");
        }
        List<Speaker> speakers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) speakers.add(readSpeaker(buf));
        return new SpeakerSettingsS2CPacket(receiver, volume, lift, cap, revision, List.copyOf(speakers));
    }

    private static Speaker readSpeaker(FriendlyByteBuf buf) {
        BlockPos pos = BlockPos.of(buf.readLong());
        SpeakerAcoustics kind = Bounded.of(buf.readUnsignedByte(), SpeakerAcoustics.class);
        int trim = buf.readUnsignedByte();
        ChannelMode channel = Bounded.of(buf.readUnsignedByte(), ChannelMode.class);
        int delay = buf.readUnsignedByte();
        int yaw = buf.readUnsignedByte();
        int pitch = buf.readByte();
        int flags = buf.readUnsignedByte();
        int placement = buf.readInt();
        if (trim > 100 || delay > PcmRing.MAX_DELAY_FRAMES || pitch < Aim.MIN_PITCH_STEP
                || pitch > Aim.MAX_PITCH_STEP || (flags & ~(HANG_BITS | DOCKED_BIT)) != 0
                || !com.nachtraben.soundstage.core.acoustics.model.Placement.valid(placement)) {
            throw new DecoderException("Speaker settings out of bounds: trim " + trim + ", delay " + delay
                    + ", pitch " + pitch + ", flags " + flags + ", placement " + placement);
        }
        boolean docked = (flags & DOCKED_BIT) != 0;
        int dx = docked ? buf.readByte() : 0;
        int dy = docked ? buf.readByte() : 0;
        int dz = docked ? buf.readByte() : 0;
        return new Speaker(pos, kind, trim, channel, delay, yaw, pitch, (flags & HANG_BITS) + 1, docked, dx, dy, dz,
                placement);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeByte(Math.max(0, Math.min(Mastering.MAX_VOLUME, volume)));
        buf.writeByte(Math.max(0, Math.min(PlayedLevel.MAX_STEPS, lift)));
        buf.writeShort(ReachLimit.of(reachCap));
        buf.writeLong(revision);
        buf.writeVarInt(speakers.size());
        for (Speaker speaker : speakers) {
            buf.writeLong(speaker.pos().asLong());
            buf.writeByte(speaker.kind().ordinal());
            buf.writeByte(Math.max(0, Math.min(100, speaker.trim())));
            buf.writeByte(speaker.channel().ordinal());
            buf.writeByte(speaker.delayFrames());
            buf.writeByte(speaker.yawStep());
            buf.writeByte(speaker.pitchStep());
            buf.writeByte((clampHang(speaker.hang()) - 1) | (speaker.docked() ? DOCKED_BIT : 0));
            buf.writeInt(com.nachtraben.soundstage.core.acoustics.model.Placement.sanitize(speaker.placement()));
            if (speaker.docked()) {
                buf.writeByte(speaker.dockX());
                buf.writeByte(speaker.dockY());
                buf.writeByte(speaker.dockZ());
            }
        }
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
