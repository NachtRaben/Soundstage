package com.nachtraben.soundstage.block;

import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.core.LockRule;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.audio.ReceiverActions;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.platform.block.SaveView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

// A linked block's copy of its receiver's lock and locking player, asked only while the receiver's chunk is not loaded.
public record LinkLock(boolean locked, @Nullable UUID owner) {
    public static final LinkLock NONE = new LinkLock(false, null);

    private static final String LOCKED = "receiverLocked";
    private static final String OWNER = "receiverOwner";

    public interface Member {
        @Nullable
        BlockPos getReceiverPos();

        void copyLock(LinkLock lock);
    }

    public static LinkLock of(IAudioReceiver receiver) {
        return new LinkLock(receiver.isLocked(), receiver.getOwnerUUID());
    }

    public boolean allows(@Nullable UUID playerId, boolean operator) {
        return LockRule.mayControl(locked, owner, playerId, operator);
    }

    // The receiver answers while it is loaded; its copy only when it is not, since no chunk is loaded to ask.
    public static boolean mayControl(Level level, @Nullable BlockPos receiverPos, LinkLock copy, Player player) {
        return refusal(level, receiverPos, copy, player) == null;
    }

    // What the player is told when a change to a linked block is refused, or null; the one gate for linking.
    public static @Nullable PlayerText refusal(Level level, @Nullable BlockPos receiverPos, LinkLock copy,
                                               Player player) {
        if (receiverPos == null) return null;
        IAudioReceiver receiver = WorldAccess.blockEntityIfLoaded(level, receiverPos) instanceof IAudioReceiver found
                ? found : null;
        if (receiver == null && !copy.allows(player.getUUID(), IAudioReceiver.operator(player))) {
            return PlayerText.of(PlayerMessage.LOCKED);
        }
        return ReceiverActions.refusal(level, receiverPos, receiver, player, Action.LINK);
    }

    // What the player is told when a change to a member block at pos is refused, or null: its receiver's gate while
    // linked, else the game's build rules there, since no lock covers an unlinked block.
    public static @Nullable PlayerText memberRefusal(Level level, BlockPos pos, @Nullable BlockPos receiverPos,
                                                     LinkLock copy, Player player) {
        if (receiverPos != null) return refusal(level, receiverPos, copy, player);
        if (!(player instanceof ServerPlayer server) || !(level instanceof ServerLevel serverLevel)) return null;
        BlockEntity member = WorldAccess.blockEntityIfLoaded(level, pos);
        if (member == null) return null;
        boolean allowed = BlockBreaks.allowed(server, serverLevel, pos, member.getBlockState(), member);
        return allowed ? null : PlayerText.of(PlayerMessage.NOT_ALLOWED);
    }

    // Whether a right-click edit of the member at pos is refused, telling the player why. The click's own interaction
    // event already guarded it, so no break event fires unless the edit takes the block back as an item.
    public static boolean refusesClick(Level level, Player player, BlockPos pos, @Nullable BlockPos receiverPos,
                                       LinkLock copy, ClickEdit edit) {
        if (!(player instanceof ServerPlayer server) || !(level instanceof ServerLevel serverLevel)) return false;
        boolean locked = refuse(player, refusal(level, receiverPos, copy, player));
        if (edit.allowed(locked, () -> BlockBreaks.mayBuildHere(server, serverLevel, pos), () -> BlockBreaks.allowed(
                server, serverLevel, pos, level.getBlockState(pos), level.getBlockEntity(pos)))) {
            return false;
        }
        if (!locked) refuse(player, PlayerText.of(PlayerMessage.NOT_ALLOWED));
        return true;
    }

    // Tells the player on their hotbar; true when there was a refusal to tell.
    public static boolean refuse(Player player, @Nullable PlayerText refused) {
        if (refused == null) return false;
        PlayerMessage.actionBar(player, PlayerMessage.of(refused));
        return true;
    }

    // What a member keeps on linking or loading: its receiver's lock when that is loaded, else what it had.
    public static LinkLock read(@Nullable Level level, @Nullable BlockPos receiverPos, LinkLock had) {
        if (receiverPos == null) return NONE;
        if (level != null && !level.isClientSide()
                && WorldAccess.blockEntityIfLoaded(level, receiverPos) instanceof IAudioReceiver receiver) {
            return of(receiver);
        }
        return had;
    }

    // Loaded members hear of a change at once; one loaded later reads the receiver when both are loaded.
    public static void push(@Nullable Level level, BlockPos receiverPos, IAudioReceiver receiver,
                            Iterable<BlockPos> members) {
        if (level == null || level.isClientSide()) return;
        LinkLock lock = of(receiver);
        for (BlockPos memberPos : members) {
            if (WorldAccess.blockEntityIfLoaded(level, memberPos) instanceof Member member
                    && receiverPos.equals(member.getReceiverPos())) {
                member.copyLock(lock);
            }
        }
    }

    public void save(SaveView.Writer out) {
        if (!locked) return;
        out.putBoolean(LOCKED, true);
        if (owner != null) out.putUuid(OWNER, owner);
    }

    public static LinkLock load(SaveView.Reader in) {
        return in.getBoolean(LOCKED, false) ? new LinkLock(true, in.getUuid(OWNER)) : NONE;
    }

    public static void forget(SaveView.Writer out) {
        out.remove(LOCKED);
        out.remove(OWNER);
    }
}
