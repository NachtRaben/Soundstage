package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.hive365.HivePictures;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.hive365.client.StationScreenPage;
import com.nachtraben.soundstage.hive365.client.StationVotes;
import com.nachtraben.soundstage.network.DisplayInfoS2CPacket;
import com.nachtraben.soundstage.network.PlayStateS2CPacket;
import dev.armadeus.armalib.ui.ArtworkCache;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

public final class ClientDisplayInfo {

    private ClientDisplayInfo() {}

    public record Info(int generation, String title, String author, @Nullable String artworkUrl,
                        long durationMillis, boolean stream, boolean pictureExpected, NoPictureReason reason,
                        long receivedNanos, @Nullable StationNowPlaying station) {

        // A station's song keeps time from when its elapsed figure arrived.
        public long stationPosition(long nowNanos) {
            if (station == null) return 0;
            long at = station.elapsedMillis() + Math.max(0, nowNanos - receivedNanos) / 1_000_000;
            return station.durationMillis() > 0 ? Math.min(at, station.durationMillis()) : at;
        }
    }

    private static final Map<BlockPos, Info> receivers = new HashMap<>();

    public static void handle(DisplayInfoS2CPacket packet) {
        if (packet.clear) {
            receivers.remove(packet.receiverPos);
            plays.remove(packet.receiverPos);
            return;
        }
        if (packet.station != null) StationVotes.voteServer(packet.voteServer);
        Info existing = receivers.get(packet.receiverPos);
        if (existing != null && existing.generation() >= packet.generation) return;
        receivers.put(packet.receiverPos, new Info(packet.generation, packet.title, packet.author,
                packet.artworkUrl, packet.durationMillis, packet.stream, packet.pictureExpected, packet.reason,
                System.nanoTime(), packet.station));
        // A display showing this station draws these first; asked now, they are on their way before the page is built.
        if (packet.station != null && StationScreenPage.wanted()
                && SoundstageAppearance.get().trackChangeToastArtwork()) {
            for (String url : HivePictures.first(packet.station, ArtworkCache::failed)) ArtworkCache.get(url);
        }
    }

    public static @Nullable Info get(BlockPos receiverPos) {
        return receivers.get(receiverPos);
    }

    public record Play(PlayState state, long heldMillis) {}

    private static final Map<BlockPos, Play> plays = new HashMap<>();

    public static void handle(PlayStateS2CPacket packet) {
        plays.put(packet.receiverPos(), new Play(packet.state(), packet.heldMillis()));
    }

    public static @Nullable Play play(BlockPos receiverPos) {
        return plays.get(receiverPos);
    }

    public static void clear() {
        receivers.clear();
        plays.clear();
    }
}
