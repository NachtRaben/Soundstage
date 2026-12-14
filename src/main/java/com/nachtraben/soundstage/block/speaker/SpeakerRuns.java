package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class SpeakerRuns {
    private SpeakerRuns() {}

    public static BlockRun.Place locate(Level level, BlockPos pos, BlockState state) {
        if (level == null || !(state.getBlock() instanceof SpeakerBlock block)) return BlockRun.SINGLE;
        SpeakerKind kind = block.kind();
        int group = kind.runGroupSize();
        Direction after = group > 1 ? kind.run().next(state.getValue(AbstractSpeakerBlock.ROTATION)) : null;
        if (after == null) return BlockRun.SINGLE;
        return BlockRun.locate(offset -> matches(state, level.getBlockState(pos.relative(after, offset)), kind),
                group);
    }

    static boolean matches(BlockState self, BlockState other, SpeakerKind kind) {
        if (other.getBlock() != self.getBlock()) return false;
        if (other.getValue(AbstractSpeakerBlock.ROTATION) != self.getValue(AbstractSpeakerBlock.ROTATION)
                || AbstractSpeakerBlock.mountOf(other) != AbstractSpeakerBlock.mountOf(self)) {
            return false;
        }
        return !kind.run().drawsAsOne()
                || other.getValue(AbstractSpeakerBlock.GRILLE) == self.getValue(AbstractSpeakerBlock.GRILLE);
    }

    // A neighbour joining or leaving moves every place along the row, so each speaker next to it forgets its own.
    public static void changed(SpeakerBlockEntity speaker) {
        Level level = speaker.getLevel();
        if (level == null || !level.isClientSide() || speaker.kind().runGroupSize() <= 1) return;
        speaker.forgetRun();
        for (Direction direction : Direction.values()) {
            for (int k = 1; k <= BlockRun.SCAN_LIMIT; k++) {
                if (!(WorldAccess.existingBlockEntity(level, speaker.getBlockPos().relative(direction, k))
                        instanceof SpeakerBlockEntity s)
                        || s.kind() != speaker.kind()) {
                    break;
                }
                s.forgetRun();
            }
        }
    }
}
