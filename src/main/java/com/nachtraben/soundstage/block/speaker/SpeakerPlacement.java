package com.nachtraben.soundstage.block.speaker;

import com.nachtraben.soundstage.audio.link.MemberChanges;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket.Placement;
import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

// Where a placed speaker points and how many boxes its hang has, as the server declares them to every listener.
public final class SpeakerPlacement {
    private SpeakerPlacement() {}

    public static Placement of(SpeakerBlockEntity speaker) {
        BlockState state = speaker.getBlockState();
        if (!state.hasProperty(AbstractSpeakerBlock.ROTATION)) return Placement.NORTH;
        float baseYaw = state.getValue(AbstractSpeakerBlock.ROTATION) * 360f / 16f;
        SpeakerBlockEntity aim = speaker.hangTop();
        float yaw = baseYaw - aim.getYawOffset();
        SpeakerKind kind = state.getBlock() instanceof SpeakerBlock block ? block.kind() : null;
        BlockRun.Place place = kind != null && kind.run().hangs() ? speaker.run() : BlockRun.SINGLE;
        return Placement.of(yaw, SpeakerAim.facePitch(kind, speaker.getMount(), aim.getPitch(), place.index()),
                place.length());
    }

    // A hang's boxes share their aim and size: one changing drops what the boxes above and below it cached. On the
    // server, along the column only and through entities already in their chunks, so loading one never creates another.
    public static void hangChanged(SpeakerBlockEntity speaker) {
        Level level = speaker.getLevel();
        speaker.forgetPlacement();
        if (level == null || level.isClientSide()) return;
        MemberChanges.changed(level, speaker.getBlockPos());
        SpeakerPlacementCheck.schedule(level, speaker.getBlockPos());
        if (!speaker.kind().run().hangs()) return;
        speaker.forgetRun();
        for (Direction direction : new Direction[] {Direction.UP, Direction.DOWN}) {
            BlockPos at = speaker.getBlockPos();
            for (int k = 1; k <= BlockRun.SCAN_LIMIT; k++) {
                at = at.relative(direction);
                if (!(WorldAccess.existingBlockEntity(level, at) instanceof SpeakerBlockEntity s)
                        || s.kind() != speaker.kind()) {
                    break;
                }
                s.forgetRun();
                s.forgetPlacement();
                MemberChanges.changed(level, at);
                SpeakerPlacementCheck.schedule(level, at);
            }
        }
    }
}
