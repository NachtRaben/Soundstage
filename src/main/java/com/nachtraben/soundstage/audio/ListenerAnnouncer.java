package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.network.ListenS2CPacket;
import com.nachtraben.soundstage.network.NetworkHandler;
import com.nachtraben.soundstage.core.link.MemberTable;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

// While a receiver plays an item its listeners fetch, everyone in reach of its speakers is told what to fetch and
// how it sounds here; whoever stops hearing it is told so once. Runs on the receiver's encoder thread.
final class ListenerAnnouncer {
    static final long STEP_NANOS = 100_000_000L;
    private static final long REPEAT_NANOS = 1_000_000_000L;

    private ListenS2CPacket last;
    private long lastSentNanos;
    private Set<ServerPlayer> told = Set.of();

    // The players told to fetch this receiver's item, who hear it.
    Set<ServerPlayer> told() {
        return told;
    }

    // A null key ends the announcement for everyone it reached.
    void step(ServerLevel level, BlockPos pos, ReceiverAudience<ServerPlayer> audience,
              @Nullable IAudioReceiver receiver, @Nullable String key, SpeakerSettingsTold settings, long nowNanos) {
        if (key == null) {
            if (!told.isEmpty()) tell(told, ListenS2CPacket.none(pos));
            told = Set.of();
            last = null;
            return;
        }
        MemberTable.Snapshot members = audience.source().snapshot();
        int volume = receiver != null ? receiver.getVolume() : IAudioReceiver.DEFAULT_VOLUME;
        ListenS2CPacket packet = new ListenS2CPacket(pos, key, members.revision(), volume,
                receiver != null && receiver.isLevelling(),
                receiver != null ? receiver.getCrossoverHz() : SpeakerCrossovers.DEFAULT_HZ);
        Set<ServerPlayer> hearers = NetworkHandler.hearers(level, pos, audience, members, volume, settings);
        Set<ServerPlayer> gone = new HashSet<>(told);
        gone.removeAll(hearers);
        if (!gone.isEmpty()) tell(gone, ListenS2CPacket.none(pos));
        if (!packet.equals(last) || nowNanos - lastSentNanos >= REPEAT_NANOS) {
            tell(hearers, packet);
            last = packet;
            lastSentNanos = nowNanos;
        } else {
            Set<ServerPlayer> newcomers = new HashSet<>(hearers);
            newcomers.removeAll(told);
            tell(newcomers, packet);
        }
        told = hearers;
    }

    private static void tell(Set<ServerPlayer> players, ListenS2CPacket packet) {
        for (ServerPlayer player : players) {
            if (!player.hasDisconnected()) Network.sendToPlayer(player, packet);
        }
    }
}
