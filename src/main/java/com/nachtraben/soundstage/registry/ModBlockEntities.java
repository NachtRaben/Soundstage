package com.nachtraben.soundstage.registry;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.TabGroup;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import dev.armadeus.armalib.platform.registry.BlockEntityTypes;
import dev.armadeus.armalib.platform.registry.Registrar;
import dev.armadeus.armalib.platform.registry.RegistryEntry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

public class ModBlockEntities {
    public static final Registrar<BlockEntityType<?>> BLOCK_ENTITIES =
            Registrar.create(SoundstageInit.MODID, Registries.BLOCK_ENTITY_TYPE);

    // One type per kind, each under the kind's id, so a saved speaker finds its own type again.
    private static final Map<SpeakerKind, RegistryEntry<BlockEntityType<SpeakerBlockEntity>>> SPEAKERS =
            new EnumMap<>(SpeakerKind.class);
    // Each type's id with its kind, so a saved chunk names the kind it holds without its block loaded.
    private static final Map<String, SpeakerKind> SPEAKER_KINDS = new HashMap<>();

    static {
        registerSpeakers(TabGroup.SPEAKERS);
        registerSpeakers(TabGroup.PLAYERS);
    }

    public static final RegistryEntry<BlockEntityType<ReceiverBlockEntity>> RECEIVER_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("receiver", () -> BlockEntityTypes.create(
                    ReceiverBlockEntity::new, true, ModBlocks.RECEIVER_BLOCK.get()));

    public static final RegistryEntry<BlockEntityType<ScreenBlockEntity>> SCREEN_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("screen", () -> BlockEntityTypes.create(
                    ScreenBlockEntity::new, true, ModBlocks.SCREEN_BLOCK.get()));

    private static void registerSpeakers(TabGroup group) {
        for (SpeakerKind kind : SpeakerKind.inTabGroup(group)) {
            SPEAKER_KINDS.put(SoundstageInit.MODID + ":" + kind.id(), kind);
            SPEAKERS.put(kind, BLOCK_ENTITIES.register(kind.id(), () -> BlockEntityTypes.create((pos, state) ->
                    kind.spec().newBlockEntity(SPEAKERS.get(kind).get(), pos, state), true,
                    ModBlocks.speaker(kind).get())));
        }
    }

    // Every kind's type, seen as a speaker's; the two kinds with their own class have typed accessors below.
    public static RegistryEntry<BlockEntityType<SpeakerBlockEntity>> speaker(SpeakerKind kind) {
        return typed(kind);
    }

    // The two kinds whose entities have a class of their own, typed as that class.
    public static RegistryEntry<BlockEntityType<PartyBoxBlockEntity>> partyBox() {
        return typed(SpeakerKind.PARTY_BOX);
    }

    public static RegistryEntry<BlockEntityType<PortableMiniBlockEntity>> portableMini() {
        return typed(SpeakerKind.PORTABLE_MINI);
    }

    @SuppressWarnings("unchecked")
    private static <T extends SpeakerBlockEntity> RegistryEntry<BlockEntityType<T>> typed(SpeakerKind kind) {
        return (RegistryEntry<BlockEntityType<T>>) (RegistryEntry<?>) SPEAKERS.get(kind);
    }

    public static void init() {
        BLOCK_ENTITIES.commit();
    }

    // The speaker kind a block entity of this type holds, by its type's id; null for any other type.
    @Nullable
    public static SpeakerKind speakerKind(String id) {
        return SPEAKER_KINDS.get(id);
    }
}
