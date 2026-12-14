package com.nachtraben.soundstage.platforms.neoforge;

//? if neoforge {
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.BlockBreaks;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import com.nachtraben.soundstage.config.AppearanceConfigSpec;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.config.SoundstageConfigSpec;
import dev.armadeus.armalib.platform.Platform;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(SoundstageInit.MODID)
public class SoundstageNeoForge {
    public SoundstageNeoForge(IEventBus modEventBus, ModContainer modContainer) {
        SoundstageConfig.install(new SoundstageConfigSpec());
        SoundstageInit.entrypoint();
        //? if >=26.1 {
        /*BlockBreaks.loader((player, level, pos, state, entity) -> !NeoForge.EVENT_BUS.post(
                new net.neoforged.neoforge.event.level.block.BreakBlockEvent(level, pos, state, player)).isCanceled());
        *///?} else {
        BlockBreaks.loader((player, level, pos, state, entity) -> !NeoForge.EVENT_BUS.post(
                new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level, pos, state, player)).isCanceled());
        //?}
        if (Platform.isClient()) {
            SoundstageAppearance.install(new AppearanceConfigSpec());
            SoundstageClientInit.clientEntrypoint();
        }
    }
}
//?}
