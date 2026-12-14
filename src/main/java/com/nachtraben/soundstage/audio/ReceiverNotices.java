package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

// Where a message about a receiver goes: its open page, else the one player who started it, on the hotbar.
public final class ReceiverNotices {

    private ReceiverNotices() {}

    // Sent to every viewer of the page; with none, only the player who started the track or share hears of it.
    public static void toViewers(ServerLevel level, BlockPos pos, @Nullable ServerPlayer starter, PlayerText text,
                                 Severity severity) {
        toViewers(level, pos, starter, text, severity, null, 0);
    }

    // The same, with the copy for the player whose request it answers carrying that request's number.
    public static void toViewers(ServerLevel level, BlockPos pos, @Nullable ServerPlayer starter, PlayerText text,
                                 Severity severity, @Nullable ServerPlayer asker, long request) {
        List<ServerPlayer> viewers = ReceiverViews.of(level, pos);
        if (viewers.isEmpty()) {
            hotbar(starter, text, severity);
            return;
        }
        String words = text.encode(ReceiverNoticeS2CPacket.MAX_TEXT);
        for (ServerPlayer viewer : viewers) {
            Network.sendToPlayer(viewer,
                    new ReceiverNoticeS2CPacket(pos, severity, words, 0, viewer == asker ? request : 0));
        }
    }

    public static void toViewers(ServerLevel level, BlockPos pos, @Nullable UUID starter, PlayerText text,
                                 Severity severity) {
        toViewers(level, pos, starter, text, severity, null, 0);
    }

    public static void toViewers(ServerLevel level, BlockPos pos, @Nullable UUID starter, PlayerText text,
                                 Severity severity, @Nullable ServerPlayer asker, long request) {
        MinecraftServer server = level.getServer();
        toViewers(level, pos, starter == null ? null : server.getPlayerList().getPlayer(starter), text, severity, asker,
                request);
    }

    // A refusal for one player's own action: on the page when they have it open, else on their hotbar.
    public static void toPlayer(ServerLevel level, BlockPos pos, ServerPlayer player, PlayerText text,
                                Severity severity) {
        toPlayer(level, pos, player, 0, text, severity);
    }

    // request names the page's own request this line answers, or is 0.
    public static void toPlayer(ServerLevel level, BlockPos pos, ServerPlayer player, long request, PlayerText text,
                                Severity severity) {
        if (ReceiverViews.of(level, pos).contains(player)) {
            Network.sendToPlayer(player, new ReceiverNoticeS2CPacket(pos, severity,
                    text.encode(ReceiverNoticeS2CPacket.MAX_TEXT), 0, request));
        } else {
            hotbar(player, text, severity);
        }
    }

    // A confirmation with Undo for the player whose change it was; with the page closed there is nothing to undo from.
    public static void offerUndo(ServerLevel level, BlockPos pos, ServerPlayer player, PlayerText text, long undo) {
        if (!ReceiverViews.of(level, pos).contains(player)) return;
        Network.sendToPlayer(player, new ReceiverNoticeS2CPacket(pos, Severity.INFO,
                text.encode(ReceiverNoticeS2CPacket.MAX_TEXT), undo, 0));
    }

    // A reason that is itself a key, carried as an argument the player's game translates inside the sentence.
    public static String reason(PlayerText inner) {
        return inner.isLiteral() ? inner.words() : PlayerText.nested(inner.key(), inner.args().toArray());
    }

    // A confirmation belongs to the open page alone: the hotbar carries nothing about a track but its trouble.
    private static void hotbar(@Nullable ServerPlayer player, PlayerText text, Severity severity) {
        if (player == null || severity == Severity.INFO) return;
        PlayerMessage.actionBar(player, PlayerMessage.of(text)
                .withStyle(severity == Severity.REFUSED ? ChatFormatting.RED : ChatFormatting.YELLOW));
    }
}
