package com.nachtraben.soundstage.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.api.Side;
import com.nachtraben.soundstage.audio.ServerTuning;
import com.nachtraben.soundstage.audio.YoutubeAccount;
import com.nachtraben.soundstage.audio.media.MediaBrowseRequests;
import com.nachtraben.soundstage.audio.media.PanelStats;
import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.VideoStatusLines;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.network.OAuthRequestS2CPacket;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import com.nachtraben.soundstage.util.PlayerMessage;
import dev.armadeus.armalib.platform.Operators;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public class SoundstageCommand {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context,
            Commands.CommandSelection selection) {
        // Soundstage's own commands are the operators'; an add-on's command states its own level.
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("soundstage")
            .requires(source -> Operators.requirement().test(source) || AddonCommands.anyAllowed(source))
            .then(Commands.literal("oauth")
                .requires(Operators.requirement())
                .executes(ctx -> {
                    triggerOAuthFlow(ctx.getSource(), YoutubeAccount.Account.TV);
                    return 1;
                })
                .then(Commands.literal("vr")
                    .executes(ctx -> {
                        triggerOAuthFlow(ctx.getSource(), YoutubeAccount.Account.VR);
                        return 1;
                    }))
            )
            .then(Commands.literal("status")
                .requires(Operators.requirement())
                .executes(ctx -> {
                    status(ctx.getSource());
                    return 1;
                })
            )
            .then(Commands.literal("reload")
                .requires(Operators.requirement())
                .executes(ctx -> {
                    reload(ctx.getSource());
                    return 1;
                })
            )
            .then(Commands.literal("tuning")
                .requires(Operators.requirement())
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player != null) ServerTuning.open(player);
                    return player != null ? 1 : 0;
                })
            );
        AddonCommands.addTo(root);
        dispatcher.register(root);
    }

    public static void status(CommandSourceStack source) {
        for (PlayerText line : videoStatus()) source.sendSystemMessage(PlayerMessage.of(line));
    }

    public static List<PlayerText> videoStatus() {
        return VideoStatusLines.lines(statusReceivers());
    }

    public static List<VideoStatusLines.Card> videoCards() {
        return VideoStatusLines.cards(statusReceivers());
    }

    private static List<VideoStatusLines.Receiver> statusReceivers() {
        Map<Object, PanelStats.ReceiverPicture> rows = PanelStats.picturesByReceiver();
        List<VideoStatusLines.Receiver> receivers = new ArrayList<>();
        for (VideoRelay relay : VideoRelay.live()) {
            List<VideoStatusLines.Player> viewers = new ArrayList<>();
            for (VideoRelay.Viewer viewer : relay.watchers()) {
                viewers.add(new VideoStatusLines.Player(viewer.player().getUUID().toString(),
                        viewer.player().getScoreboardName(), viewer.capabilities()));
            }
            receivers.add(receiver(relay, rows.get(relay), viewers));
        }
        return receivers;
    }

    // The panel's row says what the picture is doing; the relay's last decision says why it is copied.
    private static VideoStatusLines.Receiver receiver(VideoRelay relay, PanelStats.ReceiverPicture made,
                                                      List<VideoStatusLines.Player> viewers) {
        String position = relay.position().toShortString();
        ServerVideoStats.Row row = made == null ? null : made.row();
        Passthrough.Decision decision = relay.lastDecision();
        Passthrough.Decision passed = decision == null ? null : decision.passed();
        String picture = decision == null ? "" : decision.picture();
        if (row == null) {
            if (relay.passing() && passed != null) {
                return new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.SENT, "", viewers,
                        passed.cantShow(), passed.picture());
            }
            return new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.NONE, "", viewers, 0, "");
        }
        if (row.state() == ServerVideoStats.State.HELD_OUT) {
            return new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.HELD, "held", viewers, 0, "");
        }
        if (row.state() == ServerVideoStats.State.WAITING) {
            return VideoStatusLines.Receiver.waiting(position, row.reason(), viewers);
        }
        String copied = row.width() > 0 && row.height() > 0 ? row.width() + "x" + row.height() : "";
        String why = decision == null ? "" : decision.pass() ? Passthrough.Why.SOURCE : decision.why();
        return switch (row.way()) {
            case PASSED_THROUGH -> new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.SENT, "", viewers,
                    passed == null ? 0 : passed.cantShow(), passed == null ? picture : passed.picture());
            case PROVIDER -> new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.ADDON, "", viewers, 0,
                    copied);
            case PROCESSOR, CARD -> new VideoStatusLines.Receiver(position,
                    row.way() == ServerVideoStats.Way.CARD ? VideoStatusLines.Picture.CARD
                            : VideoStatusLines.Picture.PROCESSOR, why, viewers, 0,
                    picture.isEmpty() || copied.isEmpty() ? picture + copied : picture + " \u2192 " + copied);
            case SOUND_ONLY -> made.noPicture() == NoPictureReason.NONE
                    ? new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.NONE, "", viewers, 0, "")
                    : new VideoStatusLines.Receiver(position, VideoStatusLines.Picture.SOUND_ONLY,
                            "unmade_" + made.noPicture().name().toLowerCase(Locale.ROOT), viewers, 0, picture);
        };
    }

    public static void reload(CommandSourceStack source) {
        Consumer<Component> tell = source::sendSystemMessage;
        MinecraftServer server = source.getServer();
        for (PlayerText line : ServerSettingsRows.reloadFile(server, source.getTextName())) {
            tell.accept(PlayerMessage.of(line));
        }
        tell.accept(Component.translatable("chat.soundstage.reload.addons"));
        Addons.reload(Side.SERVER).thenAccept(lines -> server.execute(() -> {
            ServerSettingsRows.refresh();
            if (lines.isEmpty()) {
                tell.accept(Component.translatable("chat.soundstage.reload.no_addons"));
                return;
            }
            for (PlayerText line : lines) tell.accept(PlayerMessage.of(line));
            int refreshed = MediaBrowseRequests.refreshOpen(server);
            if (refreshed > 0) {
                tell.accept(Component.translatable(refreshed == 1 ? "chat.soundstage.reload.refreshed_one"
                        : "chat.soundstage.reload.refreshed", refreshed));
            }
        }));
    }

    private static final UUID CONSOLE = new UUID(0L, 0L);

    // The same sign-in as Server settings, so one runs at a time whichever way it was started.
    public static void triggerOAuthFlow(CommandSourceStack source, YoutubeAccount.Account account) {
        ServerPlayer player = source.getPlayer();
        Consumer<Component> send = source::sendSystemMessage;
        String refused = YoutubeAccount.startSignIn(account, player != null ? player.getUUID() : CONSOLE,
                source.getServer(),
                new YoutubeAccount.SignInListener() {
                    @Override
                    public void shown(YoutubeAccount.SignIn signIn) {
                        if (player == null || !Network.sendToPlayer(player,
                                new OAuthRequestS2CPacket(signIn.address(), signIn.code()))) {
                            send.accept(Component.translatable("chat.soundstage.oauth.go_to", signIn.address(),
                                    signIn.code(), account.label()));
                        }
                    }

                    @Override
                    public void ended(String outcome) {
                        if (outcome != null) send.accept(Component.translatable(chatKey(outcome)));
                    }
                });
        send.accept(Component.translatable(refused == null ? "chat.soundstage.oauth.starting" : chatKey(refused),
                account.label()));
    }

    private static String chatKey(String outcome) {
        return switch (outcome) {
            case YoutubeAccount.IN -> "chat.soundstage.oauth.signed_in";
            case YoutubeAccount.NOTE_YOUTUBE_OFF -> "chat.soundstage.oauth.youtube_off";
            case YoutubeAccount.PROBLEM_EXPIRED -> "chat.soundstage.oauth.expired";
            case YoutubeAccount.PROBLEM_DENIED -> "chat.soundstage.oauth.denied";
            default -> outcome;
        };
    }
}
