package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.block.speaker.SpeakerHalves.Half;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import static com.nachtraben.soundstage.block.speaker.SpeakerHalves.holdsSpeaker;

// A speaker two blocks tall, built as a door is, by the rule in SpeakerHalves.
public class TallSpeakerBlock extends SpeakerBlock {
    public static final EnumProperty<Half> HALF = EnumProperty.create("half", Half.class);
    // A pushing piston breaks it as it breaks a door, so the two halves never part.
    //? if >=26.3 {
    /*private static final PushReaction BROKEN_BY_PISTON = PushReaction.POPPED;
    *///?} else {
    private static final PushReaction BROKEN_BY_PISTON = PushReaction.DESTROY;
    //?}

    TallSpeakerBlock(SpeakerKind kind, Properties properties) {
        super(kind, properties.pushReaction(BROKEN_BY_PISTON), copy -> new TallSpeakerBlock(kind, copy));
        registerDefaultState(defaultBlockState().setValue(HALF, Half.LONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(HALF);
    }

    @Override
    protected int part(BlockState state) {
        return holdsSpeaker(state.getValue(HALF)) ? 0 : 1;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState placed = super.getStateForPlacement(context);
        Level level = context.getLevel();
        BlockPos above = context.getClickedPos().above();
        boolean room = !level.isOutsideBuildHeight(above) && level.getBlockState(above).canBeReplaced(context);
        return placed == null || !room ? null : placed.setValue(HALF, Half.LOWER);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        placeUpper(level, pos, state);
    }

    // The one way an upper half is placed: above a lower half that has just been placed or healed.
    public static void placeUpper(Level level, BlockPos pos, BlockState lower) {
        level.setBlock(pos.above(), lower.setValue(HALF, Half.UPPER), 3);
    }

    // A lone half asks for a block tick to heal in, since blocks can't be set while its chunk loads.
    public static void healLater(Level level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof TallSpeakerBlock tall && state.getValue(HALF) == Half.LONE) {
            level.scheduleTick(pos, tall, 1);
        }
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos above = pos.above();
        boolean free = !level.isOutsideBuildHeight(above) && level.getBlockState(above).canBeReplaced();
        if (!SpeakerHalves.heals(state.getValue(HALF), free)) return;
        BlockState lower = state.setValue(HALF, Half.LOWER);
        level.setBlock(pos, lower, 3);
        placeUpper(level, pos, lower);
    }

    @Override
    protected BlockPos speakerPos(BlockGetter level, BlockState state, BlockPos pos) {
        return SpeakerHalves.speakerPos(state.getValue(HALF), halfOf(level.getBlockState(pos.below())), pos);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return holdsSpeaker(state.getValue(HALF)) ? super.newBlockEntity(pos, state) : null;
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return holdsSpeaker(state.getValue(HALF)) ? super.getDrops(state, params) : List.of();
    }

    //? if >=1.21.11 {
    /*@Override
    protected BlockState updateShape(BlockState state, LevelReader level,
            net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction changed, BlockPos neighborPos,
            BlockState neighbor, RandomSource random) {
        BlockState updated = super.updateShape(state, level, ticks, pos, changed, neighborPos, neighbor, random);
        if (healsOnce(updated, changed, neighbor)) ticks.scheduleTick(pos, this, 1);
        return besidePartner(updated, changed, neighbor);
    }
    *///?} else {
    @Override
    public BlockState updateShape(BlockState state, Direction changed, BlockState neighbor, LevelAccessor level,
            BlockPos pos, BlockPos neighborPos) {
        BlockState updated = super.updateShape(state, changed, neighbor, level, pos, neighborPos);
        if (healsOnce(updated, changed, neighbor)) level.scheduleTick(pos, this, 1);
        return besidePartner(updated, changed, neighbor);
    }
    //?}

    // The block above a lone half has just been freed for its upper half.
    private static boolean healsOnce(BlockState state, Direction changed, BlockState neighbor) {
        return changed == Direction.UP && SpeakerHalves.heals(state.getValue(HALF), neighbor.canBeReplaced());
    }

    private BlockState besidePartner(BlockState state, Direction changed, BlockState neighbor) {
        Half half = state.getValue(HALF);
        return switch (SpeakerHalves.onNeighbour(half, changed, halfOf(neighbor))) {
            case KEEP -> state;
            case TAKE_PARTNER -> neighbor.setValue(HALF, half);
            case GONE -> Blocks.AIR.defaultBlockState();
        };
    }

    @Override
    protected void breaking(Level level, BlockPos pos, BlockState state, Player player) {
        if (level.isClientSide()) return;
        BlockPos below = pos.below();
        if (SpeakerHalves.takesLowerWithoutDrop(player.isCreative(), state.getValue(HALF),
                halfOf(level.getBlockState(below)))) {
            level.destroyBlock(below, false);
        }
    }

    private @Nullable Half halfOf(BlockState other) {
        return other.is(this) ? other.getValue(HALF) : null;
    }
}
