package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.ReceiverCues;
import com.nachtraben.soundstage.core.video.RecentlyUsed;
import com.nachtraben.soundstage.core.video.SubtitleCue;
import com.nachtraben.soundstage.network.SubtitlePacket;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

public final class ClientSubtitles {

    private ClientSubtitles() {}

    // Every receiver's cues in all, as sent; the receiver least recently shown or sent to goes first.
    static final long ALL_BYTES = 32L * 1024 * 1024;

    private static final Set<BlockPos> announced = new HashSet<>();
    private static final RecentlyUsed<BlockPos, ReceiverCues> receivers = new RecentlyUsed<>(ALL_BYTES,
            ReceiverCues::bytes, (pos, cues) -> announced.remove(pos));

    public static void handle(SubtitlePacket packet) {
        long now = System.nanoTime();
        receivers.use(packet.receiverPos, pos -> new ReceiverCues(), now)
                .apply(packet.generation, packet.reset, packet.cues);
        receivers.trim(now, 0);
        if (packet.reset) ClientSubtitlePictures.reset(packet.receiverPos, packet.generation);
        if (!packet.reset && !packet.cues.isEmpty() && announced.add(packet.receiverPos)) {
            LoggerFactory.getLogger("Soundstage").info("subtitles arriving for receiver {} ({} cues).",
                    packet.receiverPos.toShortString(), packet.cues.size());
        }
    }

    // The cue due on a receiver at the track's time, whose text, start and end a display reads from one lookup.
    public static @Nullable SubtitleCue active(BlockPos receiverPos, long trackMillis) {
        ReceiverCues cues = receivers.get(receiverPos, System.nanoTime());
        return cues == null ? null : cues.active(trackMillis);
    }

    public static @Nullable Integer generation(BlockPos receiverPos) {
        var cues = receivers.get(receiverPos, System.nanoTime());
        return cues == null ? null : cues.generation();
    }

    public static void clear() {
        ClientSubtitlePictures.clear();
        receivers.clear();
        announced.clear();
    }
}
