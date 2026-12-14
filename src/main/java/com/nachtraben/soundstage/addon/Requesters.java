package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.block.IAudioReceiver;
import dev.armadeus.armalib.platform.Players;
import net.minecraft.server.level.ServerPlayer;

// The player an add-on is asked for, as the API names them.
public final class Requesters {

    private Requesters() {}

    public static Requester of(ServerPlayer player) {
        if (player == null) return Requester.server();
        return new Requester(player.getUUID(), Players.name(player), IAudioReceiver.operator(player),
                Players.language(player));
    }
}
