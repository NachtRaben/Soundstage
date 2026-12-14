package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

public final class Moves {

    private Moves() {
    }

    public static void save(SaveView.Writer out, BlockPos at, @Nullable BlockPos movedFrom) {
        out.putLong("savedAt", at.asLong());
        if (movedFrom != null) out.putLong("movedFrom", movedFrom.asLong());
    }

    // Data put onto a block already in a server level arrived, even where it was saved; a chunk load builds the block
    // entity before it has a level, and a client is only told, so neither counts.
    public static @Nullable BlockPos load(SaveView.Reader in, BlockEntity self) {
        BlockPos at = self.getBlockPos();
        Long savedAt = in.getLongOrNull("savedAt");
        if (savedAt != null && savedAt != at.asLong()) return BlockPos.of(savedAt);
        Long movedFrom = in.getLongOrNull("movedFrom");
        if (movedFrom != null) return BlockPos.of(movedFrom);
        Level level = self.getLevel();
        return savedAt != null && level != null && !level.isClientSide() ? at : null;
    }

    public static void forget(SaveView.Writer out, String... links) {
        out.remove("savedAt");
        out.remove("movedFrom");
        for (String link : links) out.remove(link);
    }

    static boolean linkedTo(Level level, BlockPos member, BlockPos receiver) {
        BlockEntity found = WorldAccess.blockEntityIfLoaded(level, member);
        if (found instanceof SpeakerEndpoint speaker && SpeakerEndpoint.names(speaker, receiver)) return true;
        return found instanceof ScreenBlockEntity screen && receiver.equals(screen.getReceiverPos());
    }

    public enum Rejoin { WAIT, DONE, TOO_FAR }

    // A member whose data loaded checks in with the receiver it names: one that arrived waits for that receiver, and
    // any other asks only a loaded one, which takes it back if it dropped it while the member was carried away.
    public static Rejoin rejoin(Level level, BlockPos self, @Nullable BlockPos movedFrom,
                                @Nullable BlockPos receiverPos, boolean screen) {
        if (receiverPos == null) return Rejoin.DONE;
        if (!(WorldAccess.blockEntityIfLoaded(level, receiverPos) instanceof ReceiverBlockEntity receiver)) {
            return movedFrom == null ? Rejoin.DONE : Rejoin.WAIT;
        }
        BlockPos from = movedFrom == null ? self : movedFrom;
        if (from.equals(self) && receiver.lists(self, screen)) return Rejoin.DONE;
        return receiver.memberMoved(from, self, screen) ? Rejoin.DONE : Rejoin.TOO_FAR;
    }
}
