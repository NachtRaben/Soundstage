package com.nachtraben.soundstage.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

public final class WorldAccess {

    private WorldAccess() {}

    // The chunk itself, not isLoaded: a chunk whose ticket is up
    // but which is still on its way in would block the thread.
    @Nullable
    public static BlockEntity blockEntityIfLoaded(Level level, BlockPos pos) {
        int x = SectionPos.blockToSectionCoord(pos.getX());
        int z = SectionPos.blockToSectionCoord(pos.getZ());
        return level.getChunkSource().getChunkNow(x, z) != null ? level.getBlockEntity(pos) : null;
    }

    // Only an entity already in its chunk: a lookup that creates one from a load hook re-enters the hook without end.
    @Nullable
    public static BlockEntity existingBlockEntity(Level level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk != null ? chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) : null;
    }
}
