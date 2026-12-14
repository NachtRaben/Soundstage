package com.nachtraben.soundstage.platforms.forge;

//? if forge {
/*import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.client.SoundstageClientInit;
import net.minecraftforge.fml.common.Mod;

@Mod(SoundstageInit.MODID)
public class SoundstageForge {
    public SoundstageForge() {
        com.nachtraben.soundstage.config.SoundstageConfig.install(
                new com.nachtraben.soundstage.config.SoundstageConfigSpec());
        SoundstageInit.entrypoint();
        com.nachtraben.soundstage.block.BlockBreaks.loader((player, level, pos, state, entity) ->
                !net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                        new net.minecraftforge.event.level.BlockEvent.BreakEvent(level, pos, state, player)));
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
            com.nachtraben.soundstage.config.SoundstageAppearance.install(
                    new com.nachtraben.soundstage.config.AppearanceConfigSpec());
            SoundstageClientInit.clientEntrypoint();
        }
    }
}
*///?}
