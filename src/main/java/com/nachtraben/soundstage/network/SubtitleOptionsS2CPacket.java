package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

// One viewer's own choice and Auto. `track` names the film by a digest
// of its identifier, so a player's game can remember their choice for it.
public record SubtitleOptionsS2CPacket(BlockPos pos, List<SubtitleChoice.Option> options, String choice,
                                       @Nullable String autoKey, String track) implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, SubtitleOptionsS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "subtitle_options",
                    SubtitleOptionsS2CPacket::write, SubtitleOptionsS2CPacket::read);

    public static final int MAX_OPTIONS = 64;
    static final int MAX_KEY = 64;
    // A name travels as its words' keys and parts, which each player's game puts into their own language.
    static final int MAX_LABEL = 320;
    static final int MAX_TRACK = 32;

    public SubtitleOptionsS2CPacket {
        pos = pos.immutable();
        options = bounded(options);
        track = track == null ? "" : track;
    }

    public SubtitleOptionsS2CPacket(BlockPos pos, List<SubtitleChoice.Option> options, String choice,
                                    @Nullable String autoKey) {
        this(pos, options, choice, autoKey, "");
    }

    private static List<SubtitleChoice.Option> bounded(List<SubtitleChoice.Option> options) {
        if (options == null) return List.of();
        return List.copyOf(options.size() > MAX_OPTIONS ? options.subList(0, MAX_OPTIONS) : options);
    }

    public boolean empty() {
        return options.isEmpty();
    }

    public static SubtitleOptionsS2CPacket clear(BlockPos pos) {
        return new SubtitleOptionsS2CPacket(pos, List.of(), SubtitleChoice.AUTO, null);
    }

    private static SubtitleOptionsS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        List<SubtitleChoice.Option> options = readOptions(buf);
        String choice = buf.readUtf(MAX_KEY);
        String autoKey = buf.readBoolean() ? buf.readUtf(MAX_KEY) : null;
        String track = buf.readUtf(MAX_TRACK);
        return new SubtitleOptionsS2CPacket(pos, options, choice, autoKey, track);
    }

    private static List<SubtitleChoice.Option> readOptions(FriendlyByteBuf buf) {
        int count = Bounded.count(buf, MAX_OPTIONS, "subtitle options");
        List<SubtitleChoice.Option> options = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            options.add(new SubtitleChoice.Option(buf.readUtf(MAX_KEY), buf.readUtf(MAX_LABEL)));
        }
        return options;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        writeOptions(buf, options);
        buf.writeUtf(PacketText.clip(choice, MAX_KEY), MAX_KEY);
        buf.writeBoolean(autoKey != null);
        if (autoKey != null) buf.writeUtf(PacketText.clip(autoKey, MAX_KEY), MAX_KEY);
        buf.writeUtf(PacketText.clip(track, MAX_TRACK), MAX_TRACK);
    }

    private static void writeOptions(FriendlyByteBuf buf, List<SubtitleChoice.Option> options) {
        buf.writeVarInt(options.size());
        for (SubtitleChoice.Option option : options) {
            buf.writeUtf(PacketText.clip(option.key(), MAX_KEY), MAX_KEY);
            buf.writeUtf(PacketText.clip(option.label(), MAX_LABEL), MAX_LABEL);
        }
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
