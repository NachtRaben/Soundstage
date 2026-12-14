package com.nachtraben.soundstage;

import com.nachtraben.soundstage.core.lifetime.Lifetime;
import dev.armadeus.armalib.platform.event.LifecycleEvents;
import dev.armadeus.armalib.platform.event.PlayerEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

// What lives for one server run, and for one player's time on it. SoundstageInit adds every step, in order; each
// integrated server a game starts is a run of its own, so the executors the run owns are made fresh for it.
public final class Lifetimes {
    public enum ServerPhase { STARTING, STARTED, STOPPING, STOPPED }

    public enum PlayerPhase { JOINED, LEFT }

    public static final Lifetime<ServerPhase, MinecraftServer> SERVER_RUN =
            new Lifetime<>("server run", ServerPhase.class);
    public static final Lifetime<PlayerPhase, ServerPlayer> PLAYER = new Lifetime<>("player", PlayerPhase.class);

    private Lifetimes() {
    }

    static void listen() {
        LifecycleEvents.SERVER_STARTING.register(server -> SERVER_RUN.run(ServerPhase.STARTING, server));
        LifecycleEvents.SERVER_STARTED.register(server -> SERVER_RUN.run(ServerPhase.STARTED, server));
        LifecycleEvents.SERVER_STOPPING.register(server -> SERVER_RUN.run(ServerPhase.STOPPING, server));
        LifecycleEvents.SERVER_STOPPED.register(server -> SERVER_RUN.run(ServerPhase.STOPPED, server));
        PlayerEvents.JOIN.register(player -> PLAYER.run(PlayerPhase.JOINED, player));
        PlayerEvents.LEAVE.register(player -> PLAYER.run(PlayerPhase.LEFT, player));
    }
}
