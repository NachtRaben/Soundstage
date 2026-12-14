package com.nachtraben.soundstage.network;

import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.audio.AudioManager;
import com.nachtraben.soundstage.audio.AudioManagerState;
import com.nachtraben.soundstage.audio.ControlRange;
import com.nachtraben.soundstage.audio.ReceiverActions;
import com.nachtraben.soundstage.audio.ReceiverAudience;
import com.nachtraben.soundstage.audio.ReceiverAudiences;
import com.nachtraben.soundstage.audio.ReceiverDirectory;
import com.nachtraben.soundstage.audio.ReceiverNotices;
import com.nachtraben.soundstage.audio.ReceiverViews;
import com.nachtraben.soundstage.audio.ServerTuning;
import com.nachtraben.soundstage.audio.SpeakerSettingsTold;
import com.nachtraben.soundstage.audio.TrackScheduler;
import com.nachtraben.soundstage.audio.media.ArtworkRelay;
import com.nachtraben.soundstage.audio.media.LibraryBrowseRequests;
import com.nachtraben.soundstage.audio.media.MediaBrowseRequests;
import com.nachtraben.soundstage.audio.video.PlayerConnections;
import com.nachtraben.soundstage.audio.video.SubtitleLanguages;
import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.audio.video.ViewerCapabilities;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.LinkLock;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.AbstractSpeakerBlock;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.block.speaker.SpeakerSettings;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.item.SpeakerLinkItem;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.util.WorldAccess;
import dev.armadeus.armalib.core.network.HandlerThread;
import dev.armadeus.armalib.platform.Players;
import dev.armadeus.armalib.platform.network.Network;
import dev.armadeus.armalib.platform.network.ServerPayloadContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class NetworkHandler {

    public static void init() {
        Network.playToClient(AudioPacket.PAYLOAD, HandlerThread.NETWORK);
        Network.playToClient(ListenS2CPacket.PAYLOAD, HandlerThread.NETWORK);
        Network.playToClient(OAuthRequestS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(ReceiverViewS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(ReceiverNoticeS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(NowPlayingS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(VideoPacket.PAYLOAD, HandlerThread.MAIN);
        // Echoed as the connection reads it: a long frame on the viewer's game is not a slow connection.
        Network.playToClient(VideoMarkS2CPacket.PAYLOAD, HandlerThread.NETWORK);
        Network.playToClient(MediaBrowseReplyS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(LibraryPageS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(SubtitlePacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(SubtitlePicturePacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(SubtitleOptionsS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(RemoteOpenS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(DisplayInfoS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(VideoNoticeS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(PlayStateS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(SpeakerSettingsS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(ArtworkS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(VideoServerStatsS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(PortableCarrierS2CPacket.PAYLOAD, HandlerThread.MAIN);
        Network.playToClient(TuningS2CPacket.PAYLOAD, HandlerThread.MAIN);

        Network.playToServer(SpeakerControlC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleSpeakerControlPacket);
        Network.playToServer(SpeakerSettingC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleSpeakerSettingPacket);
        Network.playToServer(QueueOpC2SPacket.PAYLOAD, HandlerThread.MAIN, NetworkHandler::handleQueueOpPacket);
        Network.playToServer(MediaBrowseRequestC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleMediaBrowseRequest);
        Network.playToServer(LibraryBrowseC2SPacket.PAYLOAD, HandlerThread.MAIN, NetworkHandler::handleLibraryBrowse);
        Network.playToServer(ArtworkRequestC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null) ArtworkRelay.handle(player, payload);
                }));
        Network.playToServer(ScreenFitModeC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleScreenFitModePacket);
        Network.playToServer(SubtitleChoiceC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleSubtitleChoicePacket);
        Network.playToServer(SubtitleLanguageC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleSubtitleLanguagePacket);
        Network.playToServer(VideoWatchC2SPacket.PAYLOAD, HandlerThread.MAIN, NetworkHandler::handleVideoWatchPacket);
        Network.playToServer(VideoReceivedC2SPacket.PAYLOAD, HandlerThread.NETWORK, (payload, context) -> {
            ServerPlayer player = context.player();
            if (player != null) PlayerConnections.echoed(player, payload.marker());
        });
        Network.playToServer(VideoCapabilitiesC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null) ViewerCapabilities.report(player, payload.capabilities());
                }));
        Network.playToServer(VideoFailureC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleVideoFailurePacket);
        Network.playToServer(VideoServerStatsRequestC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null) VideoStatsViewers.handleRequest(player, payload);
                }));
        Network.playToServer(DisplayUnlinkC2SPacket.PAYLOAD, HandlerThread.MAIN,
                NetworkHandler::handleDisplayUnlinkPacket);
        Network.playToServer(TuningC2SPacket.PAYLOAD, HandlerThread.MAIN,
                (payload, context) -> context.queue(() -> {
                    ServerPlayer player = context.player();
                    if (player != null) ServerTuning.request(player, payload);
                }));
    }

    @Nullable
    private static SpeakerEndpoint reachableSpeaker(ServerPlayer player, BlockPos pos) {
        SpeakerEndpoint speaker = SpeakerEndpoint.at(Players.level(player), pos);
        return speaker != null && ControlRange.allowsMember(player, pos, speaker.playsFor()) ? speaker : null;
    }

    @Nullable
    private static ScreenBlockEntity reachableScreen(ServerPlayer player, BlockPos pos) {
        return WorldAccess.blockEntityIfLoaded(Players.level(player), pos) instanceof ScreenBlockEntity screen
                && ControlRange.allowsMember(player, pos, screen.getReceiverPos()) ? screen : null;
    }

    @Nullable
    private static SpeakerEndpoint editableSpeaker(ServerPlayer player, BlockPos pos) {
        ServerLevel level = Players.level(player);
        SpeakerEndpoint speaker = reachableSpeaker(player, pos);
        if (speaker == null) return null;
        if (LinkLock.refuse(player, AbstractSpeakerBlock.editRefusal(level, player, speaker))) {
            return null;
        }
        return speaker;
    }

    private static void handleSpeakerSettingPacket(SpeakerSettingC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            // Each setting of each speaker is taken four times a second, the newest waiting for its turn, before any
            // lookup or reply: a client sending it in a loop costs a few of each a second.
            long sub = packet.pos.asLong() * 16 + packet.setting.ordinal();
            if (!PacketThrottle.acquireOrHoldLatest(PacketThrottle.Kind.SPEAKER_SETTING, player.getUUID(), sub,
                    System.nanoTime() / 1_000_000L, () -> handleSpeakerSettingPacket(packet, context))) {
                return;
            }
            SpeakerEndpoint speaker = editableSpeaker(player, packet.pos);
            if (speaker == null) return;
            ServerLevel level = Players.level(player);
            switch (packet.setting) {
                case GRILLE -> {
                    speaker.setGrille(packet.a != 0f);
                    return;
                }
                case AIM -> {
                    speaker.setPitch(packet.a);
                    speaker.setYawOffset(packet.b);
                }
                case CHANNEL -> {
                    ChannelMode[] all = ChannelMode.values();
                    int index = packet.intValue();
                    // A channel the kind doesn't offer is refused; boundedMode is for saved data, not a client's ask.
                    if (index < 0 || index >= all.length
                            || SpeakerSettings.boundedMode(all[index], speaker.kind()) != all[index]) {
                        return;
                    }
                    speaker.setChannelMode(all[index]);
                }
                case DELAY -> speaker.setDelayMs(packet.intValue());
                case VOLUME -> speaker.setVolumePercent(packet.intValue());
                case MOUNT -> {
                    SpeakerMount[] all = SpeakerMount.values();
                    int index = packet.intValue();
                    BlockState state = level.getBlockState(packet.pos);
                    if (index < 0 || index >= all.length
                            || !(state.getBlock() instanceof AbstractSpeakerBlock block)
                            || !block.changeMount(level, packet.pos, state, all[index])) {
                        return;
                    }
                }
                case MIRROR -> {
                    if (!speaker.kind().supportsMirror()) return;
                    speaker.setMirrored(packet.a != 0f);
                }
            }
            SpeakerUpdates.request(level, packet.pos);
        });
    }

    private static void handleSpeakerControlPacket(SpeakerControlC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            long now = System.nanoTime();
            // A page or remote asking for its view is told it is out of reach rather than ignored, so the ask and its
            // end pass the rule's gate, under a budget of their own so a busy hand never costs a page its view.
            if (packet.action == SpeakerControlC2SPacket.Action.REQUEST_SYNC
                    || packet.action == SpeakerControlC2SPacket.Action.CLOSE_SYNC) {
                if (ClientBudget.VIEWS.take(player.getUUID(), now)) view(player, packet);
                return;
            }
            boolean taken = packet.action == SpeakerControlC2SPacket.Action.SEEK
                    ? PacketThrottle.takeOrHoldLatest(ClientBudget.CONTROLS, player.getUUID(), now,
                            () -> handleSpeakerControlPacket(packet, context))
                    : ClientBudget.CONTROLS.take(player.getUUID(), now);
            if (!taken) return;
            if (!IAudioReceiver.withinControlRange(player, packet.pos)) return;
            AudioManager.get().handleControl(packet.pos, packet.action, packet.stringData, packet.intData,
                    packet.longData, player);
        });
    }

    // The scope rides in intData and the asking page's dimension in stringData.
    private static void view(ServerPlayer player, SpeakerControlC2SPacket packet) {
        if (packet.action == SpeakerControlC2SPacket.Action.CLOSE_SYNC) {
            ReceiverViews.closed(player, packet.pos, packet.intData, packet.stringData);
        } else if (ReceiverViews.opened(player, packet.pos, packet.intData, packet.stringData)) {
            AudioManager.get().wake(packet.pos, Players.level(player));
        }
    }

    private static void handleMediaBrowseRequest(MediaBrowseRequestC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            if (!IAudioReceiver.withinControlRange(player, packet.pos)) return;
            ServerLevel level = Players.level(player);
            IAudioReceiver receiver = ReceiverDirectory.receiver(level, packet.pos);
            if (receiver == null) return;
            if (!ReceiverActions.allow(level, packet.pos, receiver, player, Action.ADD)) return;
            MediaBrowseRequests.handle(level, player, packet.pos);
        });
    }

    private static void handleLibraryBrowse(LibraryBrowseC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            if (packet.library.isEmpty()) {
                LibraryBrowseRequests.cancel(player.getUUID());
                return;
            }
            if (!IAudioReceiver.withinControlRange(player, packet.pos)) return;
            ServerLevel level = Players.level(player);
            IAudioReceiver receiver = ReceiverDirectory.receiver(level, packet.pos);
            if (receiver == null) return;
            if (!ReceiverActions.allow(level, packet.pos, receiver, player, Action.ADD)) return;
            if (!ClientBudget.LIBRARY_PAGES.take(player.getUUID(), System.nanoTime())) {
                Network.sendToPlayer(player, new LibraryPageS2CPacket(packet.pos, packet.request, true, "", 0,
                        packet.offset, List.of(), LibraryPageS2CPacket.STATUS_OK,
                        "gui.soundstage.browse.too_many"));
                return;
            }
            LibraryBrowseRequests.handle(level, player, packet);
        });
    }

    public static void forgetPlayer(UUID player) {
        ViewerCapabilities.forget(player);
        VideoRelay.forgetPlayer(player);
        SubtitleLanguages.forget(player);
        ServerSettingsRows.forget(player);
    }

    private static void handleScreenFitModePacket(ScreenFitModeC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            if (!PacketThrottle.acquireOrHoldLatest(PacketThrottle.Kind.FIT_MODE, player.getUUID(),
                    System.nanoTime() / 1_000_000L, () -> handleScreenFitModePacket(packet, context))) {
                return;
            }

            ServerLevel level = Players.level(player);
            ScreenBlockEntity screen = reachableScreen(player, packet.pos);
            if (screen == null) return;
            ScreenBlockEntity.FitMode[] modes =
                    ScreenBlockEntity.FitMode.values();
            if (packet.fitMode < 0 || packet.fitMode >= modes.length) return;
            ScreenBlockEntity.FitMode mode = modes[packet.fitMode];

            BlockPos receiverPos = screen.getReceiverPos();
            PlayerText refused = LinkLock.memberRefusal(level, packet.pos, receiverPos, screen.receiverLock(), player);
            if (refused != null) {
                ReceiverNotices.toPlayer(level, receiverPos != null ? receiverPos : packet.pos, player, refused,
                        Severity.REFUSED);
                return;
            }

            Direction facing = screen.getBlockState()
                    .getValue(ScreenBlock.FACING);
            DisplayLayout layout =
                    ScreenBlockEntity.findDisplay(level, packet.pos, facing);
            List<BlockPos> members = ScreenBlockEntity.memberPositions(packet.pos, facing, layout);
            for (BlockPos memberPos : members) {
                if (WorldAccess.blockEntityIfLoaded(level, memberPos)
                        instanceof ScreenBlockEntity member) {
                    member.setFitMode(mode);
                }
            }
        });
    }

    // A player's own subtitles: no lock, since nobody else sees the choice; the relay takes it only from a viewer.
    private static void handleSubtitleChoicePacket(SubtitleChoiceC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            if (!IAudioReceiver.withinControlRange(player, packet.pos())) return;
            if (!PacketThrottle.acquireOrHoldLatest(PacketThrottle.Kind.SUBTITLE_CHOICE, player.getUUID(),
                    System.nanoTime() / 1_000_000L, () -> handleSubtitleChoicePacket(packet, context))) {
                return;
            }
            ServerLevel level = Players.level(player);
            Object at = WorldAccess.blockEntityIfLoaded(level, packet.pos());
            BlockPos receiverPos = at instanceof ScreenBlockEntity screen
                    ? screen.getReceiverPos()
                    : at instanceof IAudioReceiver ? packet.pos() : null;
            if (receiverPos == null) return;
            if (!(WorldAccess.blockEntityIfLoaded(level, receiverPos) instanceof IAudioReceiver)) return;
            TrackScheduler scheduler = AudioManagerState.scheduler(receiverPos, level);
            VideoRelay relay = scheduler == null ? null : scheduler.videoRelay();
            if (relay == null || !relay.chooseSubtitles(player, packet.choice())) {
                ReceiverNotices.toPlayer(level, receiverPos, player,
                        PlayerText.of("chat.soundstage.subtitles.missing"), Severity.REFUSED);
            }
        });
    }

    private static void handleSubtitleLanguagePacket(SubtitleLanguageC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null) return;
            if (!PacketThrottle.acquireOrHoldLatest(PacketThrottle.Kind.SUBTITLE_LANGUAGE, player.getUUID(),
                    System.nanoTime() / 1_000_000L, () -> handleSubtitleLanguagePacket(packet, context))) {
                return;
            }
            SubtitleLanguages.tell(player.getUUID(), packet.language());
        });
    }

    // Counted only from a watcher of the run being sent, which the relay keeps by the audience rule: within range of
    // one of the receiver's screens or speakers, however far the receiver itself is.
    private static void handleVideoFailurePacket(VideoFailureC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null || !ClientBudget.DECODE_FAILURES.take(player.getUUID(), System.nanoTime())) return;
            ServerLevel level = Players.level(player);
            if (!(WorldAccess.blockEntityIfLoaded(level, packet.receiverPos()) instanceof ReceiverBlockEntity)) return;
            TrackScheduler scheduler = AudioManagerState.scheduler(packet.receiverPos(), level);
            VideoRelay relay = scheduler == null ? null : scheduler.videoRelay();
            if (relay != null) relay.viewerFailed(player, packet.generation(), packet.reason());
        });
    }

    private static void handleVideoWatchPacket(VideoWatchC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null || !ClientBudget.WATCHING.take(player.getUUID(), System.nanoTime())) return;
            ServerLevel level = Players.level(player);
            if (!(WorldAccess.blockEntityIfLoaded(level, packet.receiverPos())
                    instanceof ReceiverBlockEntity)) {
                return;
            }
            TrackScheduler scheduler =
                    AudioManagerState.scheduler(packet.receiverPos(), level);
            VideoRelay relay = scheduler == null ? null : scheduler.videoRelay();
            if (relay != null) relay.watch(player, packet.state());
        });
    }

    private static void handleDisplayUnlinkPacket(DisplayUnlinkC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null || !ClientBudget.CONTROLS.take(player.getUUID(), System.nanoTime())) return;
            ScreenBlockEntity screen = reachableScreen(player, packet.pos);
            if (screen == null) return;
            SpeakerLinkItem.unlinkDisplay(Players.level(player), player, packet.pos, screen);
        });
    }

    private static void handleQueueOpPacket(QueueOpC2SPacket packet, ServerPayloadContext context) {
        context.queue(() -> {
            ServerPlayer player = context.player();
            if (player == null || !ClientBudget.CONTROLS.take(player.getUUID(), System.nanoTime())) return;
            if (!IAudioReceiver.withinControlRange(player, packet.pos)) return;

            ServerLevel level = Players.level(player);
            IAudioReceiver receiver = ReceiverDirectory.receiver(level, packet.pos);
            if (receiver == null) return;
            if (!ReceiverActions.allow(level, packet.pos, receiver, player, Action.CONTROL)) return;

            AudioManager.get().handleQueueOp(packet.pos, packet.action, packet.entryId, packet.targetIndex, player);
        });
    }

    // Each listener holds the speakers' settings before the sound that needs them.
    public static Set<ServerPlayer> sendToTracking(ServerLevel level, BlockPos pos,
                                                  ReceiverAudience<ServerPlayer> audience, MemberTable.Snapshot members,
                                                  int volume, AudioPacket packet, SpeakerSettingsTold settings) {
        Set<ServerPlayer> recipients = hearers(level, pos, audience, members, volume, settings);
        for (ServerPlayer player : recipients) {
            Network.sendToPlayer(player, packet);
        }
        return recipients;
    }

    // The players a receiver's sound reaches, each told its speakers' settings before anything else of the receiver's
    // reaches them.
    public static Set<ServerPlayer> hearers(ServerLevel level, BlockPos pos, ReceiverAudience<ServerPlayer> audience,
                                            MemberTable.Snapshot members, int volume, SpeakerSettingsTold settings) {
        Set<ServerPlayer> recipients = unmuted(level, pos, audience.hearers());
        settings.tell(pos, members, volume, audience.liftSteps(), ReceiverAudiences.limit(), recipients);
        return recipients;
    }

    // The one rule for who hears a receiver: its audience, but those an add-on mutes for it, who are left out of its
    // pictures by the same rule.
    public static Set<ServerPlayer> audience(ServerLevel level, BlockPos pos) {
        return unmuted(level, pos, ReceiverAudiences.hearers(level, pos));
    }

    // Who is sent a receiver's pictures: those who hear it and those near one of its screens.
    public static Set<ServerPlayer> watchers(ServerLevel level, BlockPos pos) {
        ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.of(level, pos);
        if (audience == null) return new LinkedHashSet<>();
        Set<ServerPlayer> near = new LinkedHashSet<>(audience.viewers());
        near.addAll(audience.hearers());
        ReceiverHooks.dropMuted(() -> ReceiverDirectory.key(level, pos), near, ServerPlayer::getUUID);
        return near;
    }

    // The audience's own set when no add-on mutes anyone, so a frame copies nothing; no caller changes it.
    private static Set<ServerPlayer> unmuted(ServerLevel level, BlockPos pos, Set<ServerPlayer> heard) {
        if (heard.isEmpty() || !ReceiverHooks.hasMutes()) return heard;
        Set<ServerPlayer> recipients = new LinkedHashSet<>(heard);
        ReceiverHooks.dropMuted(() -> ReceiverDirectory.key(level, pos), recipients, ServerPlayer::getUUID);
        return recipients;
    }
}
