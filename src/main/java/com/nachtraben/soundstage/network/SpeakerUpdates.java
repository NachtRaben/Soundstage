package com.nachtraben.soundstage.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

// A speaker's changed settings reach everyone nearby once a tick however many packets changed them.
public final class SpeakerUpdates {

    private record Block(ServerLevel level, BlockPos pos) {}

    private static final Coalescer<Block> PENDING = new Coalescer<>();

    private SpeakerUpdates() {}

    public static void request(ServerLevel level, BlockPos pos) {
        PENDING.add(new Block(level, pos.immutable()));
    }

    public static void flush() {
        for (Block block : PENDING.drain()) {
            if (!block.level().isLoaded(block.pos())) continue;
            BlockState state = block.level().getBlockState(block.pos());
            block.level().sendBlockUpdated(block.pos(), state, state, 3);
        }
    }

    public static void forgetAll() {
        PENDING.clear();
    }
}
