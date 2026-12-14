package com.nachtraben.soundstage.audio.link;

import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.network.Coalescer;
import com.nachtraben.soundstage.util.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

// A member's or receiver's change is read once, after the tick it happened in, when the world has settled: a block
// mid-placement or a hang half-rebuilt never reaches a table.
public final class MemberChanges {

    private record Change(ServerLevel level, BlockPos pos) {}

    private record Left(ServerLevel level, BlockPos member, BlockPos receiver, boolean screen) {}

    private static final Coalescer<Change> PENDING = new Coalescer<>();
    private static final Coalescer<Left> LEFT = new Coalescer<>();

    private MemberChanges() {}

    public static void changed(@Nullable Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) PENDING.add(new Change(serverLevel, pos.immutable()));
    }

    // A member that named a receiver until now, by a relink or because its block went: that receiver judges it again.
    public static void left(@Nullable Level level, BlockPos member, @Nullable BlockPos receiver, boolean screen) {
        if (level instanceof ServerLevel serverLevel && receiver != null) {
            LEFT.add(new Left(serverLevel, member.immutable(), receiver.immutable(), screen));
        }
    }

    // A block entity removed while its chunk stays, with its block no longer there: broken, or replaced out of band.
    // An unloading chunk keeps its blocks, and its entity is not judged here at all.
    public static boolean replaced(Level level, BlockPos pos, BlockState was) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk != null && chunk.getBlockState(pos).getBlock() != was.getBlock();
    }

    public static void flush() {
        for (Change change : PENDING.drain()) apply(change.level(), change.pos());
        for (Left left : LEFT.drain()) {
            BlockEntity found = WorldAccess.blockEntityIfLoaded(left.level(), left.receiver());
            if (found instanceof ReceiverBlockEntity receiver) receiver.memberLeft(left.member(), left.screen());
        }
    }

    public static void forgetAll() {
        PENDING.clear();
        LEFT.clear();
    }

    private static void apply(ServerLevel level, BlockPos pos) {
        BlockEntity found = WorldAccess.blockEntityIfLoaded(level, pos);
        if (found instanceof ReceiverBlockEntity receiver) {
            receiver.validateMembers();
            return;
        }
        if (found instanceof PartyBoxBlockEntity box) {
            box.members().changed(box);
        }
        if (found instanceof SpeakerEndpoint member && member.isSpeaker()
                && receiverAt(level, member.playsFor()) instanceof ReceiverBlockEntity receiver) {
            receiver.members().memberChanged(member);
        }
        if (found instanceof ScreenBlockEntity screen
                && receiverAt(level, screen.getReceiverPos()) instanceof ReceiverBlockEntity receiver) {
            receiver.members().screenChanged(screen);
        }
    }

    @Nullable
    private static BlockEntity receiverAt(ServerLevel level, @Nullable BlockPos pos) {
        return pos == null ? null : WorldAccess.blockEntityIfLoaded(level, pos);
    }
}
