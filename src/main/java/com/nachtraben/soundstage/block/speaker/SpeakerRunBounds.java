package com.nachtraben.soundstage.block.speaker;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

// The space a tall kind, a row or a hang draws in, for the game's culling; null for a box drawn inside its own block.
final class SpeakerRunBounds {
    private SpeakerRunBounds() {}

    @Nullable
    static AABB of(SpeakerKind kind, BlockPos pos, BlockRun.Place place) {
        if (kind.heightBlocks() > 1) {
            return new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0, pos.getY() + kind.heightBlocks(),
                    pos.getZ() + 1.0);
        }
        return switch (kind.run().shape()) {
            case LONE -> null;
            case ROW -> {
                int n = place.length();
                yield new AABB(pos.getX() - n, pos.getY(), pos.getZ() - n, pos.getX() + n + 1, pos.getY() + 1.0,
                        pos.getZ() + n + 1);
            }
            case HANGING_COLUMN -> {
                // The hang is drawn from the top box's frame: any aim keeps this box within its reach of its centre.
                double reach = LineArrayHang.reachBlocks(place.index());
                BlockPos top = pos.above(place.index());
                yield new AABB(top.getX() + 0.5 - reach, top.getY() + 0.5 - reach, top.getZ() + 0.5 - reach,
                        top.getX() + 0.5 + reach, top.getY() + 0.5 + reach, top.getZ() + 0.5 + reach);
            }
        };
    }
}
