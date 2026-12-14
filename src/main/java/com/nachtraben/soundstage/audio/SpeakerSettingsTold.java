package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.TellOnce;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

// Who holds a receiver's current speaker settings: a newcomer, or everyone after the member table, the volume, what
// the stream plays over 100% or the limit changes, is sent them ahead of the next sound. The encoder's thread alone.
public final class SpeakerSettingsTold {
    private final TellOnce<ServerPlayer> told = new TellOnce<>();
    private SpeakerSettingsS2CPacket packet;
    private Set<ServerPlayer> lastHeard = Set.of();

    public void tell(BlockPos receiver, MemberTable.Snapshot members, int volume, int lift, int limit,
                     Set<ServerPlayer> listeners) {
        long stamp = ((((members.revision() << 8) | volume & 0xFF) << 5 | lift & 0x1F) << 11) | limit & 0x7FF;
        if (told.begin(stamp, listeners)) packet = null;
        for (ServerPlayer player : listeners) {
            if (!told.needs(player)) continue;
            if (packet == null) packet = SpeakerSettingsS2CPacket.of(receiver, volume, lift, limit, members);
            Network.sendToPlayer(player, packet);
        }
    }

    // While nothing is sent, as when paused, whoever leaves the audience is forgotten all the same: a player who went
    // to another dimension and back has lost these settings. The audience's set is a new one only when it changes.
    public void heard(Set<ServerPlayer> hearers) {
        if (hearers == lastHeard) return;
        lastHeard = hearers;
        told.keep(hearers);
    }
}
