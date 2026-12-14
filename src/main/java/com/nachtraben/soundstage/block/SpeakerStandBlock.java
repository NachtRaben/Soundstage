package com.nachtraben.soundstage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

public class SpeakerStandBlock extends Block {
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(2.5, 0.0, 2.5, 13.5, 1.4, 13.5),
            Block.box(6.6, 1.4, 6.6, 9.4, 14.8, 9.4),
            Block.box(2.5, 14.8, 2.5, 13.5, 16.0, 13.5));

    public SpeakerStandBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return SHAPE;
    }
}
