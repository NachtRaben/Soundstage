package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.core.video.SubtitleRecall;
import com.nachtraben.soundstage.network.SubtitleChoiceC2SPacket;
import com.nachtraben.soundstage.network.SubtitleOptionsS2CPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ClientSubtitleOptions {

    private ClientSubtitleOptions() {}

    private static final Map<BlockPos, SubtitleOptionsS2CPacket> receivers = new HashMap<>();
    // Kept for the game's whole session, across worlds, as the receiver's own memory once was across plays.
    private static final SubtitleRecall RECALL = new SubtitleRecall();

    public static void handle(SubtitleOptionsS2CPacket packet) {
        if (packet.empty()) receivers.remove(packet.pos());
        else receivers.put(packet.pos(), packet);
        if (packet.empty()) return;
        List<String> offered = packet.options().stream().map(SubtitleChoice.Option::key).toList();
        String again = RECALL.recall(packet.pos().toShortString(), packet.track(), packet.choice(), offered,
                System.nanoTime());
        if (again != null) ClientNetwork.sendToServer(new SubtitleChoiceC2SPacket(packet.pos(), again));
    }

    // Every way a player chooses a track tells this once it is sent, so the choice is remembered for the film there.
    public static void remember(@Nullable BlockPos receiverPos, String choice) {
        SubtitleOptionsS2CPacket shown = receiverPos == null ? null : receivers.get(receiverPos);
        if (shown != null) RECALL.chosen(shown.track(), choice);
    }

    public static @Nullable SubtitleOptionsS2CPacket get(@Nullable BlockPos receiverPos) {
        return receiverPos == null ? null : receivers.get(receiverPos);
    }

    public static void clear() {
        receivers.clear();
    }
}
