package com.nachtraben.soundstage.registry;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.ReceiverBlock;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.SpeakerStandBlock;
import com.nachtraben.soundstage.block.SubPoleBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.TabGroup;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import dev.armadeus.armalib.platform.registry.Registrar;
import dev.armadeus.armalib.platform.registry.RegistryEntry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import java.util.EnumMap;
import java.util.Map;

public class ModBlocks {
    public static final Registrar<Block> BLOCKS = Registrar.create(SoundstageInit.MODID, Registries.BLOCK);

    private static BlockBehaviour.Properties props(String name) {
        BlockBehaviour.Properties properties = BlockBehaviour.Properties.of();
        //? if >=1.21.11 {
        /*properties.setId(net.minecraft.resources.ResourceKey.create(Registries.BLOCK,
                ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, name)));
        *///?}
        return properties;
    }

    private static final Map<SpeakerKind, RegistryEntry<Block>> SPEAKERS = new EnumMap<>(SpeakerKind.class);

    static {
        registerSpeakers(TabGroup.SPEAKERS);
    }

    public static final RegistryEntry<Block> SPEAKER_STAND_BLOCK = BLOCKS.register("speaker_stand", () ->
            new SpeakerStandBlock(props("speaker_stand").mapColor(MapColor.METAL).sound(SoundType.METAL)
                    .strength(1.5f, 6.0f).noOcclusion())
    );

    public static final RegistryEntry<Block> SUB_POLE_BLOCK = BLOCKS.register("sub_pole", () ->
            new SubPoleBlock(props("sub_pole").mapColor(MapColor.METAL).sound(SoundType.METAL)
                    .strength(1.5f, 6.0f).noOcclusion())
    );

    static {
        registerSpeakers(TabGroup.PLAYERS);
    }

    public static final RegistryEntry<Block> RECEIVER_BLOCK = BLOCKS.register("receiver", () ->
            new ReceiverBlock(props("receiver").mapColor(MapColor.METAL).sound(SoundType.METAL).strength(1.5f, 6.0f)
                    .noOcclusion())
    );

    public static final RegistryEntry<Block> SCREEN_BLOCK = BLOCKS.register("screen", () ->
            new ScreenBlock(props("screen").mapColor(MapColor.COLOR_BLACK).sound(SoundType.METAL).strength(1.5f, 6.0f)
                    .noOcclusion())
    );

    // Registered under the kind's id, in the kinds' order, so the ids and their order stay as they were.
    private static void registerSpeakers(TabGroup group) {
        for (SpeakerKind kind : SpeakerKind.inTabGroup(group)) {
            SPEAKERS.put(kind, BLOCKS.register(kind.id(), () -> kind.spec().newBlock(kind,
                    props(kind.id()).noOcclusion())));
        }
    }

    public static RegistryEntry<Block> speaker(SpeakerKind kind) {
        return SPEAKERS.get(kind);
    }

    public static void init() {
        BLOCKS.commit();
    }
}
