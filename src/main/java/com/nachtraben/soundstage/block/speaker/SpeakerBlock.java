package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

import java.util.function.Function;

public class SpeakerBlock extends AbstractSpeakerBlock {

    private final SpeakerKind kind;

    public SpeakerBlock(SpeakerKind kind, Properties properties) {
        this(kind, properties, copy -> new SpeakerBlock(kind, copy));
    }

    protected SpeakerBlock(SpeakerKind kind, Properties properties,
            Function<Properties, ? extends BaseEntityBlock> copy) {
        super(properties, copy);
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(MOUNT, kind.defaultMount()));
    }

    // A kind's height decides its block: one taller than a block claims the block above, as a door does.
    public static SpeakerBlock of(SpeakerKind kind, Properties properties) {
        return switch (kind.heightBlocks()) {
            case 1 -> new SpeakerBlock(kind, properties);
            case 2 -> new TallSpeakerBlock(kind, properties);
            default -> throw new IllegalArgumentException(kind + " is taller than two blocks");
        };
    }

    // Which block of the speaker a state is, counted up from the speaker's own.
    protected int part(BlockState state) {
        return 0;
    }

    @Override
    public SpeakerKind kind() {
        return kind;
    }

    @Override
    public @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return kind.shape(state.getValue(ROTATION), state.getValue(MOUNT), part(state));
    }

    @Override
    public @NotNull VoxelShape getCollisionShape(@NotNull BlockState state, @NotNull BlockGetter level,
            @NotNull BlockPos pos, @NotNull CollisionContext context) {
        return kind.shape(state.getValue(ROTATION), state.getValue(MOUNT), part(state));
    }

    @Override
    public BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return ModBlockEntities.speaker(kind).get().create(pos, state);
    }
}
