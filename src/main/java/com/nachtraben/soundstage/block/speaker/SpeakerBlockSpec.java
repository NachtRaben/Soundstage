package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.item.DescribedBlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

import java.util.Locale;
import java.util.function.Supplier;

// What the game needs to register and place a kind: its id (block, item and block entity type alike), its block's
// look, the tool that mines it, how it joins neighbours, where the creative tab shows it and the classes it is made of.
public record SpeakerBlockSpec(String id, BlockLook look, Tool tool, boolean musicSource, SpeakerRun run,
                               boolean movesBehindGrille, TabGroup tabGroup, BlockMaker block,
                               BlockEntityMaker blockEntity, ItemMaker item) {

    public enum Tool {
        AXE,
        PICKAXE;

        public String tag() {
            return "minecraft:mineable/" + name().toLowerCase(Locale.ROOT);
        }
    }

    // The creative tab lists the speakers before the stands, and the players beside the receiver; so does registration.
    public enum TabGroup {
        SPEAKERS,
        PLAYERS
    }

    // Suppliers, so a kind's plain data can be read without the game's classes loaded.
    public record BlockLook(Supplier<MapColor> mapColor, Supplier<SoundType> sound, float strength,
                            float resistance) {
        public BlockBehaviour.Properties apply(BlockBehaviour.Properties properties) {
            return properties.mapColor(mapColor.get()).sound(sound.get()).strength(strength, resistance);
        }
    }

    public interface BlockMaker {
        SpeakerBlock make(SpeakerKind kind, BlockBehaviour.Properties properties);
    }

    public interface BlockEntityMaker {
        SpeakerBlockEntity make(BlockEntityType<?> type, BlockPos pos, BlockState state);
    }

    public interface ItemMaker {
        Item make(SpeakerKind kind, Block block, Item.Properties properties);
    }

    // A plain speaker: its own block and block entity and a described item, listed with the speakers.
    public static SpeakerBlockSpec of(String id, BlockLook look, Tool tool) {
        return new SpeakerBlockSpec(id, look, tool, true, SpeakerRun.LONE, false, TabGroup.SPEAKERS,
                (kind, properties) -> SpeakerBlock.of(kind, properties),
                (type, pos, state) -> new SpeakerBlockEntity(type, pos, state),
                (kind, block, properties) -> new DescribedBlockItem(block, properties, kind.id(), true));
    }

    public SpeakerBlockSpec joins(SpeakerRun run) {
        return new SpeakerBlockSpec(id, look, tool, musicSource, run, movesBehindGrille, tabGroup, block, blockEntity,
                item);
    }

    // Its drivers show through the grille, so their motion is drawn whatever the finish.
    public SpeakerBlockSpec motionThroughGrille() {
        return new SpeakerBlockSpec(id, look, tool, musicSource, run, true, tabGroup, block, blockEntity, item);
    }

    // Not in the music_source tag, so parrots and allays don't take it for music; its build row says the same.
    public SpeakerBlockSpec notMusicSource() {
        return new SpeakerBlockSpec(id, look, tool, false, run, movesBehindGrille, tabGroup, block, blockEntity, item);
    }

    public SpeakerBlockSpec shownWith(TabGroup group) {
        return new SpeakerBlockSpec(id, look, tool, musicSource, run, movesBehindGrille, group, block, blockEntity,
                item);
    }

    // A kind with its own block and block entity classes.
    public SpeakerBlockSpec madeOf(BlockMaker block, BlockEntityMaker blockEntity) {
        return new SpeakerBlockSpec(id, look, tool, musicSource, run, movesBehindGrille, tabGroup, block, blockEntity,
                item);
    }

    public SpeakerBlockSpec itemOf(ItemMaker item) {
        return new SpeakerBlockSpec(id, look, tool, musicSource, run, movesBehindGrille, tabGroup, block, blockEntity,
                item);
    }

    public SpeakerBlock newBlock(SpeakerKind kind, BlockBehaviour.Properties properties) {
        return block.make(kind, look.apply(properties));
    }

    public SpeakerBlockEntity newBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return blockEntity.make(type, pos, state);
    }

    public Item newItem(SpeakerKind kind, Block block, Item.Properties properties) {
        return item.make(kind, block, properties);
    }
}
