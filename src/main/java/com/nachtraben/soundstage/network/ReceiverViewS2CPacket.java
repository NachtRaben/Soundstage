package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.config.SoundstageSettings;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.view.ReceiverView;
import dev.armadeus.armalib.platform.network.Bounded;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// A receiver's page as the server sends it: the parts named by sections, or, out of reach, only that it is.
public record ReceiverViewS2CPacket(BlockPos pos, boolean reachable, int sections, ReceiverView view)
        implements CustomPacketPayload {
    public static final Payload<FriendlyByteBuf, ReceiverViewS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "receiver_view_s2c", ReceiverViewS2CPacket::write,
                    ReceiverViewS2CPacket::read);

    public static final int MAX_AUDIO_OPTIONS = 64;
    public static final int MAX_QUEUE_ENTRIES = SoundstageSettings.MAX_QUEUE_SIZE + 1;
    static final int MAX_AUDIO_KEY = 64;
    // A name travels as its words' keys and parts, which each player's game puts into their own language.
    static final int MAX_AUDIO_LABEL = 320;
    static final int MAX_QUEUE_ARTIST = 120;
    static final int MAX_TEXT = TrackText.MAX_TEXT;
    static final int MAX_ADDRESS = 2048;
    // Rows stop here, under the game's 1 MiB payload limit with room for the rest of the packet.
    static final int MAX_QUEUE_BYTES = 640 << 10;
    static final int MAX_MEMBERS = ReceiverBlockEntity.MAX_SPEAKERS;
    static final int MAX_KIND = 32;
    static final int MAX_WALLS = 256;
    static final int MAX_LOOP_MODE = 2;
    static final int MAX_CROSSOVER = 1000;

    public ReceiverViewS2CPacket {
        sections = reachable ? sections & ReceiverView.ALL : 0;
    }

    public static ReceiverViewS2CPacket away(BlockPos pos) {
        return new ReceiverViewS2CPacket(pos, false, 0, ReceiverView.EMPTY);
    }

    public boolean has(int section) {
        return (sections & section) != 0;
    }

    private static ReceiverViewS2CPacket read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        if (!buf.readBoolean()) return away(pos);
        int sections = buf.readUnsignedByte();
        if ((sections & ~ReceiverView.ALL) != 0) throw new DecoderException("Receiver view names parts " + sections);
        ReceiverView.Controls controls = (sections & ReceiverView.CONTROLS) != 0 ? readControls(buf)
                : ReceiverView.Controls.DEFAULT;
        ReceiverView.Track track = (sections & ReceiverView.TRACK) != 0 ? readTrack(buf) : ReceiverView.Track.NONE;
        List<ReceiverView.QueueRow> queue = (sections & ReceiverView.QUEUE) != 0 ? readQueue(buf) : List.of();
        List<ReceiverView.Member> members = (sections & ReceiverView.MEMBERS) != 0 ? readMembers(buf) : List.of();
        ReceiverView.Displays displays = (sections & ReceiverView.DISPLAYS) != 0 ? readDisplays(buf)
                : ReceiverView.Displays.NONE;
        return new ReceiverViewS2CPacket(pos, true, sections, new ReceiverView(controls, track, queue, members,
                displays));
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(pos);
        buf.writeBoolean(reachable);
        if (!reachable) return;
        buf.writeByte(sections);
        if (has(ReceiverView.CONTROLS)) writeControls(buf, view.controls());
        if (has(ReceiverView.TRACK)) writeTrack(buf, view.track());
        if (has(ReceiverView.QUEUE)) writeQueue(buf, view.queue());
        if (has(ReceiverView.MEMBERS)) writeMembers(buf, view.members());
        if (has(ReceiverView.DISPLAYS)) writeDisplays(buf, view.displays());
    }

    private static ReceiverView.Controls readControls(FriendlyByteBuf buf) {
        int volume = buf.readVarInt();
        int loop = buf.readVarInt();
        int crossover = buf.readVarInt();
        if (volume < 0 || volume > Mastering.MAX_VOLUME || loop < 0 || loop > MAX_LOOP_MODE || crossover < 0
                || crossover > MAX_CROSSOVER) {
            throw new DecoderException("Receiver view names volume " + volume + ", loop " + loop + ", crossover "
                    + crossover);
        }
        boolean shuffle = buf.readBoolean();
        boolean locked = buf.readBoolean();
        UUID owner = buf.readBoolean() ? buf.readUUID() : null;
        boolean picture = buf.readBoolean();
        boolean levelling = buf.readBoolean();
        boolean browse = buf.readBoolean();
        boolean playing = buf.readBoolean();
        return new ReceiverView.Controls(volume, loop, shuffle, locked, owner, picture, levelling, crossover, browse,
                playing);
    }

    private static void writeControls(FriendlyByteBuf buf, ReceiverView.Controls controls) {
        buf.writeVarInt(Math.max(0, Math.min(Mastering.MAX_VOLUME, controls.volume())));
        buf.writeVarInt(Math.max(0, Math.min(MAX_LOOP_MODE, controls.loopMode())));
        buf.writeVarInt(Math.max(0, Math.min(MAX_CROSSOVER, controls.crossoverHz())));
        buf.writeBoolean(controls.shuffle());
        buf.writeBoolean(controls.locked());
        buf.writeBoolean(controls.owner() != null);
        if (controls.owner() != null) buf.writeUUID(controls.owner());
        buf.writeBoolean(controls.picture());
        buf.writeBoolean(controls.levelling());
        buf.writeBoolean(controls.browse());
        buf.writeBoolean(controls.playing());
    }

    private static ReceiverView.Track readTrack(FriendlyByteBuf buf) {
        String title = buf.readUtf(MAX_TEXT);
        String artist = buf.readUtf(MAX_TEXT);
        String thumbnail = buf.readUtf(MAX_ADDRESS);
        PlayState state = PlayState.byId(buf.readByte());
        long position = buf.readLong();
        long duration = buf.readLong();
        int seeks = buf.readVarInt();
        AudioChoice.Offer audio = buf.readBoolean() ? readAudio(buf) : null;
        return new ReceiverView.Track(title, artist, thumbnail, state, position, duration, seeks, audio);
    }

    private static void writeTrack(FriendlyByteBuf buf, ReceiverView.Track track) {
        buf.writeUtf(PacketText.clip(track.title(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(track.artist(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.address(track.thumbnail(), MAX_ADDRESS), MAX_ADDRESS);
        buf.writeByte(track.state().ordinal());
        buf.writeLong(track.position());
        buf.writeLong(track.duration());
        buf.writeVarInt(track.seeks());
        buf.writeBoolean(track.audio() != null);
        if (track.audio() != null) writeAudio(buf, track.audio());
    }

    private static AudioChoice.Offer readAudio(FriendlyByteBuf buf) {
        int count = Bounded.count(buf, MAX_AUDIO_OPTIONS, "audio tracks");
        List<AudioChoice.Option> options = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            options.add(new AudioChoice.Option(buf.readUtf(MAX_AUDIO_KEY), buf.readUtf(MAX_AUDIO_LABEL)));
        }
        String selected = buf.readUtf(MAX_AUDIO_KEY);
        String defaultLabel = buf.readBoolean() ? buf.readUtf(MAX_AUDIO_LABEL) : null;
        String missingLanguage = buf.readBoolean() ? buf.readUtf(MAX_AUDIO_LABEL) : null;
        return new AudioChoice.Offer(options, selected, defaultLabel, missingLanguage);
    }

    private static void writeAudio(FriendlyByteBuf buf, AudioChoice.Offer audio) {
        List<AudioChoice.Option> options = audio.options();
        int count = Math.min(options.size(), MAX_AUDIO_OPTIONS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            buf.writeUtf(PacketText.clip(options.get(i).key(), MAX_AUDIO_KEY), MAX_AUDIO_KEY);
            buf.writeUtf(PacketText.clip(options.get(i).label(), MAX_AUDIO_LABEL), MAX_AUDIO_LABEL);
        }
        buf.writeUtf(PacketText.clip(audio.selected(), MAX_AUDIO_KEY), MAX_AUDIO_KEY);
        buf.writeBoolean(audio.defaultLabel() != null);
        if (audio.defaultLabel() != null) {
            buf.writeUtf(PacketText.clip(audio.defaultLabel(), MAX_AUDIO_LABEL), MAX_AUDIO_LABEL);
        }
        buf.writeBoolean(audio.missingLanguage() != null);
        if (audio.missingLanguage() != null) {
            buf.writeUtf(PacketText.clip(audio.missingLanguage(), MAX_AUDIO_LABEL), MAX_AUDIO_LABEL);
        }
    }

    private static List<ReceiverView.QueueRow> readQueue(FriendlyByteBuf buf) {
        int size = Bounded.count(buf.readInt(), MAX_QUEUE_ENTRIES, "queued tracks");
        List<ReceiverView.QueueRow> rows = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String title = buf.readUtf(MAX_TEXT);
            rows.add(new ReceiverView.QueueRow(buf.readLong(), title, buf.readUtf(MAX_QUEUE_ARTIST), buf.readLong()));
        }
        return rows;
    }

    private static void writeQueue(FriendlyByteBuf buf, List<ReceiverView.QueueRow> queue) {
        int countAt = buf.writerIndex();
        buf.writeInt(0);
        int start = buf.writerIndex();
        int sent = 0;
        for (ReceiverView.QueueRow row : queue) {
            if (sent == MAX_QUEUE_ENTRIES || buf.writerIndex() - start > MAX_QUEUE_BYTES) break;
            buf.writeUtf(PacketText.clip(row.title(), MAX_TEXT), MAX_TEXT);
            buf.writeLong(row.id());
            buf.writeUtf(PacketText.clip(row.artist(), MAX_QUEUE_ARTIST), MAX_QUEUE_ARTIST);
            buf.writeLong(row.durationMillis());
            sent++;
        }
        buf.setInt(countAt, sent);
    }

    private static List<ReceiverView.Member> readMembers(FriendlyByteBuf buf) {
        int count = Bounded.count(buf, MAX_MEMBERS, "linked speakers");
        List<ReceiverView.Member> members = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long pos = buf.readLong();
            String kind = buf.readUtf(MAX_KIND);
            members.add(new ReceiverView.Member(pos, kind, Bounded.of(buf.readUnsignedByte(), ChannelMode.class)));
        }
        return members;
    }

    private static void writeMembers(FriendlyByteBuf buf, List<ReceiverView.Member> members) {
        int count = Math.min(members.size(), MAX_MEMBERS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            ReceiverView.Member member = members.get(i);
            buf.writeLong(member.pos());
            buf.writeUtf(PacketText.clip(member.kind(), MAX_KIND), MAX_KIND);
            buf.writeByte(member.channel().ordinal());
        }
    }

    private static ReceiverView.Displays readDisplays(FriendlyByteBuf buf) {
        int unloaded = buf.readVarInt();
        if (unloaded < 0 || unloaded > MAX_MEMBERS) throw new DecoderException("Receiver view names " + unloaded
                + " screens not loaded");
        int count = Bounded.count(buf, MAX_WALLS, "displays");
        List<ReceiverView.Wall> walls = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long anchor = buf.readLong();
            int width = buf.readUnsignedByte();
            int height = buf.readUnsignedByte();
            int facing = buf.readUnsignedByte();
            if (width < 1 || height < 1 || width > DisplayLayout.MAX_SPAN || height > DisplayLayout.MAX_SPAN
                    || facing >= ReceiverView.Wall.FACINGS.size()) {
                throw new DecoderException("Receiver view names a " + width + " by " + height + " display facing "
                        + facing);
            }
            walls.add(new ReceiverView.Wall(anchor, width, height, facing, buf.readBoolean()));
        }
        return new ReceiverView.Displays(walls, unloaded);
    }

    private static void writeDisplays(FriendlyByteBuf buf, ReceiverView.Displays displays) {
        buf.writeVarInt(Math.max(0, Math.min(MAX_MEMBERS, displays.unloaded())));
        int count = Math.min(displays.walls().size(), MAX_WALLS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            ReceiverView.Wall wall = displays.walls().get(i);
            buf.writeLong(wall.anchor());
            buf.writeByte(Math.max(1, Math.min(DisplayLayout.MAX_SPAN, wall.width())));
            buf.writeByte(Math.max(1, Math.min(DisplayLayout.MAX_SPAN, wall.height())));
            buf.writeByte(Math.max(0, Math.min(ReceiverView.Wall.FACINGS.size() - 1, wall.facing())));
            buf.writeBoolean(wall.fill());
        }
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
