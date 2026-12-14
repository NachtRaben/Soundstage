package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.audio.link.MemberSource;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.ControlReach;
import com.nachtraben.soundstage.core.link.MemberBoxes;
import com.nachtraben.soundstage.core.link.MemberEntry;
import dev.armadeus.armalib.platform.Players;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

// ControlReach on the server: speakers count playing or not (the audience's layout, else the member table), sound only
// while the server sends it to the player unmuted, so a stopped receiver is reached only near it or its speakers.
public final class ControlRange {
    private ControlRange() {
    }

    public static boolean allows(ServerPlayer player, BlockPos pos) {
        ServerLevel level = Players.level(player);
        return ControlReach.allows(distanceSq(player, pos), () -> nearestSpeakerSq(level, pos, player),
                () -> heard(level, pos, player));
    }

    // A linked block's own controls: from within range of itself, or wherever its receiver may be used.
    public static boolean allowsMember(ServerPlayer player, BlockPos member, @Nullable BlockPos receiver) {
        return ControlReach.allowsMember(distanceSq(player, member),
                () -> receiver != null && IAudioReceiver.withinControlRange(player, receiver));
    }

    private static double distanceSq(ServerPlayer player, BlockPos pos) {
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    private static double nearestSpeakerSq(ServerLevel level, BlockPos pos, ServerPlayer player) {
        ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.of(level, pos);
        MemberBoxes speakers;
        if (audience != null) {
            speakers = audience.speakerBoxes();
        } else {
            IAudioReceiver receiver = ReceiverDirectory.receiver(level, pos);
            if (receiver == null) return Double.POSITIVE_INFINITY;
            speakers = layOut(receiver.members());
        }
        return speakers.distanceSq(player.getX(), player.getY(), player.getZ());
    }

    private static MemberBoxes layOut(MemberSource source) {
        MemberBoxes boxes = new MemberBoxes();
        List<MemberEntry> members = source.members();
        for (int i = 0; i < members.size(); i++) {
            MemberEntry entry = members.get(i);
            if (!entry.audio() || !entry.validated()) continue;
            long at = source.soundsFrom(entry);
            boxes.add(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at));
        }
        boxes.finish();
        return boxes;
    }

    // One of the hearers the server sends the receiver's sound to: a membership test, and one mute check.
    private static boolean heard(ServerLevel level, BlockPos pos, ServerPlayer player) {
        ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.of(level, pos);
        if (audience == null || !audience.hearers().contains(player)) return false;
        return !ReceiverHooks.hasMutes()
                || !ReceiverHooks.muted(ReceiverDirectory.key(level, pos), player.getUUID());
    }
}
