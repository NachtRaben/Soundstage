package com.nachtraben.soundstage.registry;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockSpec.TabGroup;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.item.DescribedBlockItem;
import com.nachtraben.soundstage.item.RemoteItem;
import com.nachtraben.soundstage.item.SpeakerLinkItem;
import dev.armadeus.armalib.platform.registry.Registrar;
import dev.armadeus.armalib.platform.registry.RegistryEntry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class ModItems {
    public static final Registrar<Item> ITEMS = Registrar.create(SoundstageInit.MODID, Registries.ITEM);

    private static Item.Properties itemProps(String name) {
        Item.Properties properties = new Item.Properties();
        //? if >=1.21.11 {
        /*properties.setId(net.minecraft.resources.ResourceKey.create(Registries.ITEM,
                ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, name)));
        *///?}
        return properties;
    }

    private static Item.Properties blockItemProps(String name) {
        Item.Properties properties = itemProps(name);
        //? if >=1.21.11 {
        /*properties.useBlockDescriptionPrefix();
        *///?}
        return properties;
    }

    private static final Map<SpeakerKind, RegistryEntry<Item>> SPEAKERS = new EnumMap<>(SpeakerKind.class);

    static {
        registerSpeakers(TabGroup.SPEAKERS);
    }

    public static final RegistryEntry<Item> SPEAKER_STAND_ITEM = ITEMS.register("speaker_stand", () ->
            new DescribedBlockItem(ModBlocks.SPEAKER_STAND_BLOCK.get(), blockItemProps("speaker_stand"),
                    "speaker_stand", false)
    );

    public static final RegistryEntry<Item> SUB_POLE_ITEM = ITEMS.register("sub_pole", () ->
            new DescribedBlockItem(ModBlocks.SUB_POLE_BLOCK.get(), blockItemProps("sub_pole"),
                    "sub_pole", false)
    );

    static {
        registerSpeakers(TabGroup.PLAYERS);
    }

    public static final RegistryEntry<Item> RECEIVER_ITEM = ITEMS.register("receiver", () ->
            new DescribedBlockItem(ModBlocks.RECEIVER_BLOCK.get(), blockItemProps("receiver"), "receiver", false)
    );

    public static final RegistryEntry<Item> SCREEN_ITEM = ITEMS.register("screen", () ->
            new DescribedBlockItem(ModBlocks.SCREEN_BLOCK.get(), blockItemProps("screen"), "screen", true)
    );

    public static final RegistryEntry<Item> SPEAKER_LINK = ITEMS.register("speaker_link", () ->
            new SpeakerLinkItem(itemProps("speaker_link").stacksTo(1))
    );

    public static final RegistryEntry<Item> REMOTE = ITEMS.register("remote", () ->
            new RemoteItem(itemProps("remote").stacksTo(1))
    );

    private static void registerSpeakers(TabGroup group) {
        for (SpeakerKind kind : SpeakerKind.inTabGroup(group)) {
            SPEAKERS.put(kind, ITEMS.register(kind.id(), () -> kind.spec().newItem(kind,
                    ModBlocks.speaker(kind).get(), blockItemProps(kind.id()))));
        }
    }

    public static RegistryEntry<Item> speaker(SpeakerKind kind) {
        return SPEAKERS.get(kind);
    }

    // The creative tab lists every item in the order it is registered.
    public static List<RegistryEntry<? extends Item>> inTabOrder() {
        return ITEMS.entries();
    }

    public static void init() {
        ITEMS.commit();
    }
}
