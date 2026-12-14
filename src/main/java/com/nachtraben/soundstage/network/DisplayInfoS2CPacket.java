package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.hive365.VoteRequest;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import dev.armadeus.armalib.platform.network.Payload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class DisplayInfoS2CPacket implements CustomPacketPayload {

    public static final Payload<FriendlyByteBuf, DisplayInfoS2CPacket> PAYLOAD =
            Payload.of(SoundstageInit.MODID, "display_info_s2c",
                    DisplayInfoS2CPacket::write, DisplayInfoS2CPacket::new);

    private static final int MAX_TEXT = 256;
    private static final int MAX_ID = 64;

    public final BlockPos receiverPos;
    public final int generation;
    public final String title;
    public final String author;
    public final @Nullable String artworkUrl;
    public final long durationMillis;
    public final boolean stream;
    public final boolean pictureExpected;
    public final boolean clear;
    public final NoPictureReason reason;
    // A featured station's extras for its look; its title, artist, art and length ride the fields above.
    public final @Nullable StationNowPlaying station;
    // The server's name when it sends its players' votes itself; empty when each game votes on its own.
    public final String voteServer;

    public DisplayInfoS2CPacket(BlockPos receiverPos, int generation, String title, String author,
                                 @Nullable String artworkUrl, long durationMillis, boolean stream,
                                 boolean pictureExpected, boolean clear, NoPictureReason reason) {
        this(receiverPos, generation, title, author, artworkUrl, durationMillis, stream, pictureExpected, clear,
                reason, null);
    }

    public DisplayInfoS2CPacket(BlockPos receiverPos, int generation, String title, String author,
                                 @Nullable String artworkUrl, long durationMillis, boolean stream,
                                 boolean pictureExpected, boolean clear, NoPictureReason reason,
                                 @Nullable StationNowPlaying station) {
        this(receiverPos, generation, title, author, artworkUrl, durationMillis, stream, pictureExpected, clear,
                reason, station, "");
    }

    public DisplayInfoS2CPacket(BlockPos receiverPos, int generation, String title, String author,
                                 @Nullable String artworkUrl, long durationMillis, boolean stream,
                                 boolean pictureExpected, boolean clear, NoPictureReason reason,
                                 @Nullable StationNowPlaying station, String voteServer) {
        this.station = station;
        this.voteServer = station == null || voteServer == null ? "" : voteServer;
        this.receiverPos = receiverPos;
        this.generation = generation;
        this.title = title == null ? "" : title;
        this.author = author == null ? "" : author;
        this.artworkUrl = artworkUrl;
        this.durationMillis = durationMillis;
        this.stream = stream;
        this.pictureExpected = pictureExpected;
        this.clear = clear;
        this.reason = reason == null ? NoPictureReason.NONE : reason;
    }

    public static DisplayInfoS2CPacket clear(BlockPos receiverPos, int generation) {
        return new DisplayInfoS2CPacket(receiverPos, generation, "", "", null, 0L, false, false, true,
                NoPictureReason.NONE);
    }

    public DisplayInfoS2CPacket(FriendlyByteBuf buf) {
        this.receiverPos = buf.readBlockPos();
        this.generation = buf.readVarInt();
        this.title = buf.readUtf(MAX_TEXT);
        this.author = buf.readUtf(MAX_TEXT);
        String artwork = buf.readUtf(MAX_TEXT);
        this.artworkUrl = artwork.isEmpty() ? null : artwork;
        this.durationMillis = buf.readLong();
        this.stream = buf.readBoolean();
        this.pictureExpected = buf.readBoolean();
        this.clear = buf.readBoolean();
        try {
            this.reason = NoPictureReason.ofOrdinal(buf.readVarInt());
        } catch (IllegalArgumentException e) {
            throw new DecoderException(e.getMessage());
        }
        if (!buf.readBoolean()) {
            this.station = null;
            this.voteServer = "";
            return;
        }
        String id = buf.readUtf(FeaturedStations.MAX_ID);
        boolean live = buf.readBoolean();
        boolean placeholder = buf.readBoolean();
        String dj = buf.readUtf(MAX_TEXT);
        String show = buf.readUtf(MAX_TEXT);
        String djArt = buf.readUtf(MAX_TEXT);
        String nextTitle = buf.readUtf(MAX_TEXT);
        String nextArtist = buf.readUtf(MAX_TEXT);
        long elapsed = buf.readVarLong();
        String songId = buf.readUtf(MAX_ID);
        String nextArt = buf.readUtf(MAX_TEXT);
        int count = buf.readVarInt();
        if (count < 0 || count > StationNowPlaying.MAX_HISTORY) throw new DecoderException("history " + count);
        List<StationNowPlaying.Played> history = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            history.add(new StationNowPlaying.Played(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT),
                    buf.readUtf(MAX_TEXT)));
        }
        this.voteServer = buf.readUtf(VoteRequest.MAX_SERVER_NAME);
        this.station = new StationNowPlaying(id, title, author, artworkUrl == null ? "" : artworkUrl, placeholder,
                live, dj, show, djArt, nextTitle, nextArtist, durationMillis, elapsed, songId, nextArt, history);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(receiverPos);
        buf.writeVarInt(generation);
        buf.writeUtf(PacketText.clip(title, MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(author, MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.address(artworkUrl, MAX_TEXT), MAX_TEXT);
        buf.writeLong(durationMillis);
        buf.writeBoolean(stream);
        buf.writeBoolean(pictureExpected);
        buf.writeBoolean(clear);
        buf.writeVarInt(reason.ordinal());
        buf.writeBoolean(station != null);
        if (station == null) return;
        buf.writeUtf(PacketText.clip(station.stationId(), FeaturedStations.MAX_ID), FeaturedStations.MAX_ID);
        buf.writeBoolean(station.live());
        buf.writeBoolean(station.placeholderArt());
        buf.writeUtf(PacketText.clip(station.dj(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(station.show(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.address(station.djArt(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(station.nextTitle(), MAX_TEXT), MAX_TEXT);
        buf.writeUtf(PacketText.clip(station.nextArtist(), MAX_TEXT), MAX_TEXT);
        buf.writeVarLong(Math.max(0, station.elapsedMillis()));
        buf.writeUtf(PacketText.clip(station.songId(), MAX_ID), MAX_ID);
        buf.writeUtf(PacketText.address(station.nextArt(), MAX_TEXT), MAX_TEXT);
        int count = Math.min(StationNowPlaying.MAX_HISTORY, station.history().size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            StationNowPlaying.Played played = station.history().get(i);
            buf.writeUtf(PacketText.clip(played.title(), MAX_TEXT), MAX_TEXT);
            buf.writeUtf(PacketText.clip(played.artist(), MAX_TEXT), MAX_TEXT);
            buf.writeUtf(PacketText.address(played.art(), MAX_TEXT), MAX_TEXT);
        }
        buf.writeUtf(PacketText.clip(voteServer, VoteRequest.MAX_SERVER_NAME), VoteRequest.MAX_SERVER_NAME);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return PAYLOAD.type();
    }
}
