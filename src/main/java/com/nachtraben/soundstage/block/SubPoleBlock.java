package com.nachtraben.soundstage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

public class SubPoleBlock extends Block {
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(6.2, 0.0, 6.2, 9.8, 1.2, 9.8),
            Block.box(6.6, 1.2, 6.6, 9.4, 10.2, 9.4),
            Block.box(7.2, 10.2, 7.2, 8.8, 15.0, 8.8),
            Block.box(5.8, 15.0, 5.8, 10.2, 16.0, 10.2));

    public SubPoleBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return SHAPE;
    }
}
