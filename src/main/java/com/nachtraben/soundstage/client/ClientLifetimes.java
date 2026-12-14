package com.nachtraben.soundstage.client;

import com.mojang.blaze3d.audio.Library;
import com.nachtraben.soundstage.core.lifetime.Lifetime;
import dev.armadeus.armalib.platform.client.event.ClientPlayerEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

// What lives for one world the game joins, until it leaves, and for one start of the sound engine. SoundstageClientInit
// adds every step, in order; the executors the world owns are made fresh for each world.
public final class ClientLifetimes {
    public enum WorldPhase { JOINED, LEVEL_CHANGED, LEFT }

    public enum EnginePhase { STARTED }

    public static final Lifetime<WorldPhase, LocalPlayer> WORLD = new Lifetime<>("client world", WorldPhase.class);
    public static final Lifetime<EnginePhase, Library> SOUND_ENGINE =
            new Lifetime<>("sound engine", EnginePhase.class);

    private ClientLifetimes() {
    }

    static void listen() {
        ClientPlayerEvents.JOIN.register(player -> WORLD.run(WorldPhase.JOINED, player));
        // A level change comes with a respawn, which has already made the game's player the new one.
        ClientPlayerEvents.LEVEL_CHANGED.register((oldLevel, newLevel) ->
                WORLD.run(WorldPhase.LEVEL_CHANGED, Minecraft.getInstance().player));
        ClientPlayerEvents.LEAVE.register(player -> WORLD.run(WorldPhase.LEFT, player));
    }
}
