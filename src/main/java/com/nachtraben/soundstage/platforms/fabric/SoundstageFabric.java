package com.nachtraben.soundstage.platforms.fabric;

//? if fabric {
/*import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.config.SoundstageConfigSpec;
import net.fabricmc.api.ModInitializer;

public final class SoundstageFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SoundstageConfig.install(new SoundstageConfigSpec());
        SoundstageInit.entrypoint();
        com.nachtraben.soundstage.block.BlockBreaks.loader((player, level, pos, state, entity) ->
                net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.invoker()
                        .beforeBlockBreak(level, player, pos, state, entity));
    }
}
*///?}
