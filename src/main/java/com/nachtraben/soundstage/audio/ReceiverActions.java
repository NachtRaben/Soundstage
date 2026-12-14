package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.addon.ReceiverPermissions;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.api.receiver.ActionRequest;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.Verdict;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.util.PlayerMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Predicate;

// The one gate a player's action on a receiver passes: the receiver's lock, then the server's permission node for the
// action, then the add-ons' gates. On a player's own game only the lock is known.
public final class ReceiverActions {
    private ReceiverActions() {
    }

    // What the player is told when the action is refused, or null when it is allowed.
    public static @Nullable PlayerText refusal(Level level, BlockPos pos, @Nullable IAudioReceiver receiver,
                                               Player player, Action action) {
        if (action == Action.LOCK) {
            if (receiver == null || !receiver.mayToggleLock(player)) {
                return PlayerText.of("chat.soundstage.lock.owner_only");
            }
        } else if (receiver != null && !receiver.mayControl(player)) {
            return PlayerText.of(PlayerMessage.LOCKED);
        }
        return beyondLock(level, pos, receiver, player, action);
    }

    // The checks after the lock, for a caller that asked the lock itself (a linked block's copy of an unloaded one's).
    public static @Nullable PlayerText beyondLock(Level level, BlockPos pos, @Nullable IAudioReceiver receiver,
                                                  Player player, Action action) {
        if (!(player instanceof ServerPlayer server) || !(level instanceof ServerLevel serverLevel)) return null;
        return afterLock(action, server.getUUID(), ReceiverDirectory.key(serverLevel, pos),
                receiver == null ? null : ReceiverDirectory.handle(serverLevel, pos),
                asked -> ReceiverPermissions.allows(server, asked));
    }

    // The node, then the add-ons' gates, with the node's answer passed in.
    static @Nullable PlayerText afterLock(Action action, UUID player, ReceiverKey key, @Nullable Receiver receiver,
                                          Predicate<Action> node) {
        if (!node.test(action)) return PlayerText.of(ApiTracks.NOT_ALLOWED);
        if (!ReceiverHooks.hasActionGates()) return null;
        Verdict verdict = ReceiverHooks.action(new ActionRequest(player, action, key, receiver));
        return verdict.allowed() ? null : ApiTracks.reason(verdict);
    }

    // True when allowed; otherwise the player reads why, on the receiver's page when they have it open.
    public static boolean allow(ServerLevel level, BlockPos pos, @Nullable IAudioReceiver receiver, ServerPlayer player,
                                Action action) {
        PlayerText refused = refusal(level, pos, receiver, player, action);
        if (refused == null) return true;
        ReceiverNotices.toPlayer(level, pos, player, refused, Severity.REFUSED);
        return false;
    }
}
