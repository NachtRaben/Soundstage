package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.link.MemberSource;
import com.nachtraben.soundstage.core.link.MemberEntry;
import com.nachtraben.soundstage.addon.Addons;
import com.nachtraben.soundstage.addon.Requesters;
import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.LiveFeed;
import com.nachtraben.soundstage.api.LiveStart;
import com.nachtraben.soundstage.audio.media.AddonReference;
import com.nachtraben.soundstage.audio.media.AddonSourceManager;
import com.nachtraben.soundstage.audio.media.MediaFolderSourceManager;
import com.nachtraben.soundstage.audio.media.SearchLibrary;
import com.nachtraben.soundstage.audio.media.TwitchVideoSourceManager;
import com.nachtraben.soundstage.audio.media.WebMediaSourceManager;
import com.nachtraben.soundstage.audio.media.YoutubeVideoSourceManager;
import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.command.SoundstageCommand;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.TrackQueue;
import com.nachtraben.soundstage.core.TrackText;
import com.nachtraben.soundstage.core.AudioSourceRegistry;
import com.nachtraben.soundstage.core.YoutubeSignIn;
import com.nachtraben.soundstage.api.receiver.Action;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.core.IdentityScopedKey;
import com.nachtraben.soundstage.core.IdleReclaim;
import com.nachtraben.soundstage.core.InFlightLimit;
import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.core.YoutubeUpdateNotice;
import com.nachtraben.soundstage.hive365.StationsLibrary;
import com.nachtraben.soundstage.core.PlaylistPolicy;
import com.nachtraben.soundstage.core.QueueUndo;
import com.nachtraben.soundstage.core.PrivateNetworkAccess;
import com.nachtraben.soundstage.core.QueueAdmission;
import com.nachtraben.soundstage.core.SourceKey;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.listen.ListenedSourceManager;
import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;
import com.nachtraben.soundstage.network.QueueOpC2SPacket;
import com.nachtraben.soundstage.network.SpeakerControlC2SPacket;
import com.nachtraben.soundstage.util.ServerTasks;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.io.MessageInput;
import com.sedmelluq.discord.lavaplayer.tools.io.MessageOutput;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Operators;
import dev.armadeus.armalib.platform.Players;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.http.OauthClient;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import lombok.Getter;
import lombok.experimental.Accessors;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Accessors(fluent = true)
public class AudioManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // Referencing this class builds LavaPlayer and its HTTP clients; ask AudioManagerState.created() first.
    @Getter
    private static final AudioManager get = new AudioManager();
    @Getter
    private final AudioPlayerManager playerManager;
    private final ListenedSourceManager listened = new ListenedSourceManager();
    private final Map<IdentityScopedKey<ServerLevel, BlockPos>, AudioPlayer> activePlayers = new ConcurrentHashMap<>();
    private final Map<IdentityScopedKey<ServerLevel, BlockPos>, TrackScheduler> trackSchedulers =
            new ConcurrentHashMap<>();
    private final Map<IdentityScopedKey<ServerLevel, BlockPos>, AudioEncoder> activeEncoders =
            new ConcurrentHashMap<>();
    private final Map<IdentityScopedKey<ServerLevel, BlockPos>, VideoRelay> activeRelays =
            new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleanupService =
            Executors.newSingleThreadScheduledExecutor(DaemonThreads.named("Soundstage-Idle-Sweep"));
    public static final int MAX_PENDING_LOADS = 8;
    private final InFlightLimit<IdentityScopedKey<ServerLevel, BlockPos>> pendingLoads =
            new InFlightLimit<>(MAX_PENDING_LOADS);
    private final Map<IdentityScopedKey<ServerLevel, BlockPos>, Long> lastActiveMillis = new ConcurrentHashMap<>();

    private final AudioSourceRegistry.Result sources;

    private AudioManager() {
        LibraryLogs.quiet();

        List<AudioSourceManager> first = new ArrayList<>();
        first.add(listened);
        if (Addons.hasResolvers()) first.add(new AddonSourceManager());
        // Not gated: it refuses for itself while turned off, and says so to the player.
        first.add(new MediaFolderSourceManager());
        this.sources = AudioSourceRegistry.create(SoundstageConfig.get(), first,
                YoutubeVideoSourceManager::new,
                TwitchVideoSourceManager::new,
                WebMediaSourceManager::new);
        this.playerManager = sources.playerManager();
        // A seek drops the old position's buffered sound at once instead of playing it out until the target decodes.
        playerManager.setUseSeekGhosting(false);

        cleanupService.scheduleAtFixedRate(this::cleanupIdlePlayers, 5, 5, TimeUnit.MINUTES);
        AudioManagerState.markCreated();
    }

    private static IdentityScopedKey<ServerLevel, BlockPos> sessionKey(ServerLevel level, BlockPos pos) {
        return IdentityScopedKey.of(level, pos.immutable());
    }

    public AudioPlayer getOrCreatePlayer(BlockPos pos, ServerLevel level) {
        // No session where sound can't be encoded or the server is stopping: every caller takes a missing one as no
        // receiver to play.
        if (!SoundSupport.available() || AudioManagerState.stopping(level.getServer())) return null;
        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        IAudioReceiver currentReceiver = ReceiverDirectory.receiver(level, key.local());
        TrackScheduler existingScheduler = trackSchedulers.get(key);
        if (existingScheduler != null && !existingScheduler.ownsReceiver(currentReceiver)) {
            removePlayer(key);
        }
        return activePlayers.computeIfAbsent(key, ignored -> {
            BlockPos receiverPos = key.local();
            IAudioReceiver receiver = currentReceiver;
            AudioPlayer player = playerManager.createPlayer();
            lastActiveMillis.put(key, System.currentTimeMillis());
            VideoRelay relay =
                    VideoRelay.forReceiver(player, level, receiverPos, receiver);
            TrackScheduler scheduler =
                    new TrackScheduler(player, receiverPos, level, receiver, relay, this::encodeTrack,
                            new ApiTracks(level, receiverPos), home(level, receiverPos));
            player.addListener(scheduler);
            trackSchedulers.put(key, scheduler);

            ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.start(key, receiver, player);
            if (receiver != null) {
                player.setVolume(Math.min(receiver.getVolume(),
                        IAudioReceiver.LAVAPLAYER_MAX_VOLUME));
                scheduler.setLoopMode(receiver.getLoopMode());
                scheduler.setShuffle(receiver.isShuffle());

                String savedTrack = receiver.getCurrentTrackData();
                boolean hasQueue = receiver.getQueueData() != null && !receiver.getQueueData().isEmpty();
                if ((savedTrack != null && !savedTrack.isEmpty()) || hasQueue) {
                    // Restored past the cap, a receiver waits paused: walking away and back cannot step over it.
                    boolean resumes = receiver.isPlaying() && underCap();
                    if (receiver.isPlaying() && !resumes) {
                        LOGGER.info("Receiver at {} is restored paused: {} receivers are already playing.",
                                receiverPos, SoundstageConfig.get().maxPlayingReceivers());
                    }
                    player.setPaused(!resumes);
                    restoreState(receiverPos, level, receiver, scheduler, resumes);
                }
            }

            if (relay != null) {
                MemberSource members = audience.source();
                relay.surround().setWanted(members::wantsSurround);
            }
            startEncoder(key, player, scheduler, audience, receiver);
            if (relay != null) {
                relay.start();
                activeRelays.put(key, relay);
            }
            return player;
        });
    }

    private void restoreState(BlockPos pos, ServerLevel level, IAudioReceiver cbe, TrackScheduler scheduler,
                              boolean playing) {
        String currentData = cbe.getCurrentTrackData();
        long savedPosition = cbe.getCurrentTrackPosition();
        List<String> queueData = new ArrayList<>(cbe.getQueueData());

        int restored = 0;
        int failed = 0;

        AudioTrack current = null;
        if (currentData != null && !currentData.isEmpty()) {
            current = decodeTrack(currentData);
            if (current != null) {
                restored++;
            } else {
                failed++;
                LOGGER.warn("Receiver at {} could not decode its saved current track; it will not resume.", pos);
            }
        }
        List<TrackQueue.Kept> queued = new ArrayList<>(queueData.size());
        for (String qData : queueData) {
            AudioTrack t = decodeTrack(qData);
            if (t != null) {
                queued.add(new TrackQueue.Kept(t, qData));
                restored++;
            } else {
                failed++;
            }
        }
        scheduler.restore(current, savedPosition, queued, playing, cbe.isQueueResumes());

        scheduler.persistToReceiver();

        if (failed > 0) {
            LOGGER.warn("Receiver at {} restored {} track(s) and dropped {} that would not decode. "
                    + "Persisted tracks are LavaPlayer's own encoding, so a source that has changed "
                    + "shape since they were saved renders them unreadable.", pos, restored, failed);
        } else if (restored > 0) {
            LOGGER.info("Receiver at {} restored {} track(s) from saved state.", pos, restored);
        }
    }

    // The one place a session's encoder is made: when the session starts, and again after one stopped on an error.
    private void startEncoder(IdentityScopedKey<ServerLevel, BlockPos> key, AudioPlayer player,
                              TrackScheduler scheduler, ReceiverAudience<ServerPlayer> audience,
                              @Nullable IAudioReceiver receiver) {
        VideoRelay relay = scheduler.videoRelay();
        AudioEncoder encoder = new AudioEncoder();
        encoder.setSurround(relay != null ? relay.surround() : null);
        encoder.setVideoRelay(relay);
        encoder.startEncodingLoop(player, key.scope(), key.local(), audience, receiver);
        activeEncoders.put(key, encoder);
        scheduler.attach(encoder);
    }

    public AudioPlayer getPlayer(BlockPos pos, ServerLevel level) {
        AudioPlayer player = getOrCreatePlayer(pos, level);
        if (player != null) restartEncoder(sessionKey(level, pos), true);
        return player;
    }

    // An encoder that stopped on an error is made again at once for a control, and by the audiences' tick only when
    // it had run a while, so a fault that strikes at every start doesn't loop. On the server thread.
    void restartEncoder(IdentityScopedKey<ServerLevel, BlockPos> key, boolean byControl) {
        AudioEncoder encoder = activeEncoders.get(key);
        if (encoder == null || encoder.isAlive() || !byControl && !encoder.failedAfterRunning()) return;
        AudioPlayer player = activePlayers.get(key);
        TrackScheduler scheduler = trackSchedulers.get(key);
        if (player == null || scheduler == null) return;
        encoder.stop();
        IAudioReceiver receiver = ReceiverDirectory.receiver(key.scope(), key.local());
        ReceiverAudience<ServerPlayer> audience = ReceiverAudiences.of(key.scope(), key.local());
        if (audience == null) audience = ReceiverAudiences.start(key, receiver, player);
        startEncoder(key, player, scheduler, audience, receiver);
    }

    public String encodeTrack(AudioTrack track) {
        if (track instanceof LiveInputTrack) return "";
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            playerManager.encodeTrack(new MessageOutput(baos), track);
            String encoded = Base64.getEncoder().encodeToString(baos.toByteArray());
            if (TrackText.saved(encoded)) return encoded;
            LOGGER.warn("A track's saved form is over {} characters, so its receiver is saved without it",
                    TrackText.MAX_SAVED);
            return "";
        } catch (Exception e) {
            LOGGER.error("Failed to encode track for persistence", e);
            return "";
        }
    }

    public AudioTrack decodeTrack(String base64) {
        try {
            byte[] data = Base64.getDecoder().decode(base64);
            ByteArrayInputStream bais = new ByteArrayInputStream(data);
            return listened.adopt(playerManager.decodeTrack(new MessageInput(bais)).decodedTrack);
        } catch (Exception e) {
            LOGGER.error("Failed to decode a persisted track; dropping it from the restored queue", e);
            return null;
        }
    }

    public void removePlayer(BlockPos pos, ServerLevel level) {
        removePlayer(sessionKey(level, pos));
    }

    private void removePlayer(IdentityScopedKey<ServerLevel, BlockPos> key) {
        try {
            TrackScheduler scheduler = trackSchedulers.get(key);
            if (scheduler != null) {
                scheduler.beginTeardown();
                LiveInputSessions.endAllFor(scheduler, LiveEnd.RECEIVER_GONE);
                trackSchedulers.remove(key, scheduler);
            } else {
                trackSchedulers.remove(key);
            }
            ReceiverAudiences.stop(key);
        } finally {
            release(key);
        }
    }

    // Let go whatever failed before, or the encoder's thread would decode a live stream on after the world closed.
    private void release(IdentityScopedKey<ServerLevel, BlockPos> key) {
        AudioPlayer player = activePlayers.remove(key);
        try {
            if (player != null) player.destroy();
        } finally {
            lastActiveMillis.remove(key);
            pendingLoads.forget(key);
            AudioEncoder encoder = activeEncoders.remove(key);
            try {
                if (encoder != null) encoder.stop();
            } finally {
                VideoRelay relay = activeRelays.remove(key);
                if (relay != null) relay.stop();
            }
        }
    }

    private volatile YoutubeUpdateNotice youtubeNotice = new YoutubeUpdateNotice();

    // Operators and the log hear once per server start that an update may fix YouTube. A track's failure arrives on
    // its player's thread, and the player list and chat belong to the server's.
    public void youtubeFailed(@Nullable MinecraftServer server, String source, @Nullable String raw) {
        if (server == null || !YoutubeUpdateNotice.looksLikeYoutubeChange(source, raw)) return;
        YoutubeUpdateNotice notice = youtubeNotice;
        String text = YoutubeUpdateNotice.text(source, raw);
        server.execute(() -> {
            if (notice.takeLog(text)) LOGGER.warn(text);
            for (ServerPlayer operator : server.getPlayerList().getPlayers()) {
                if (Operators.isOperator(operator) && notice.takeOperator(operator.getUUID())) {
                    tellYoutubeUpdate(operator, text);
                }
            }
        });
    }

    // An operator who joins after a failure nobody was online to see.
    void youtubeOperatorJoined(ServerPlayer player) {
        if (!Operators.isOperator(player)) return;
        String text = youtubeNotice.takeOnJoin(player.getUUID());
        if (text != null) tellYoutubeUpdate(player, text);
    }

    private static void tellYoutubeUpdate(ServerPlayer operator, String text) {
        operator.sendSystemMessage(Component.literal(text).withStyle(linkStyle()));
    }

    private static Style linkStyle() {
        //? if >=1.21.11 {
        /*return Style.EMPTY.withClickEvent(new ClickEvent.OpenUrl(URI.create(YoutubeUpdateNotice.ADDRESS)));
        *///?} else {
        return Style.EMPTY.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, YoutubeUpdateNotice.ADDRESS));
        //?}
    }

    // A restart resumes where the server stopped.
    void shutdown() {
        youtubeNotice = new YoutubeUpdateNotice();
        List<Runnable> saves = new ArrayList<>();
        for (TrackScheduler scheduler : trackSchedulers.values()) saves.add(scheduler::stopWithServer);
        Runnable tearDown = () -> ServerStop.each(List.copyOf(activePlayers.keySet()), this::removePlayer,
                "tearing down a receiver");
        ServerStop.run(ReceiverBroadcasts::serverStopping, saves, LiveInputSessions::forgetAll, tearDown);
        activePlayers.clear();
        trackSchedulers.clear();
        activeEncoders.clear();
        activeRelays.clear();
        lastActiveMillis.clear();
        pendingLoads.clear();
        ReceiverAudiences.forgetAll();
    }

    private static boolean needsLiveTrack(SpeakerControlC2SPacket.Action action) {
        return switch (action) {
            case PLAY_PAUSE, SKIP, SEEK, QUEUE, QUEUE_FOUND -> true;
            case STOP, REQUEST_SYNC, CLOSE_SYNC, SET_VOLUME, TOGGLE_LOOP, TOGGLE_SHUFFLE,
                    TOGGLE_LOCK, TOGGLE_PICTURE, TOGGLE_LEVELLING, CHOOSE_AUDIO, SET_CROSSOVER -> false;
        };
    }

    public boolean reviveIfNeeded(BlockPos pos, ServerLevel level) {
        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        TrackScheduler scheduler = trackSchedulers.get(key);
        if (scheduler == null || !scheduler.isReclaimed()) return false;
        if (scheduler.getPlayer().getPlayingTrack() != null) return false;

        IAudioReceiver cbe = currentReceiver(key, scheduler);
        if (cbe == null) {
            return false;
        }
        String currentData = cbe.getCurrentTrackData();
        if (currentData == null || currentData.isEmpty()) {
            LOGGER.warn("Receiver at {} is reclaimed but holds no snapshot to revive from.", pos);
            return false;
        }
        LOGGER.info("Receiver at {} was reclaimed while idle; reviving from saved state.", pos);
        AudioTrack track = decodeTrack(currentData);
        if (track == null) {
            LOGGER.warn("Receiver at {} could not decode its saved current track; it will not resume.", pos);
            return false;
        }
        if (cbe.getCurrentTrackPosition() > 0) scheduler.setPendingSeek(cbe.getCurrentTrackPosition());
        scheduler.revive(track);
        LOGGER.info("Receiver at {} restored 1 track(s) from saved state.", pos);
        return true;
    }

    void resumeAfterServerPause(BlockPos pos, ServerLevel level, AudioPlayer expected) {
        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        if (activePlayers.get(key) != expected) return;
        TrackScheduler scheduler = trackSchedulers.get(key);
        if (scheduler == null || currentReceiver(key, scheduler) == null) {
            expected.setPaused(false);
            return;
        }
        if (reviveIfNeeded(pos, level)) {
            expected.setPaused(false);
        } else {
            scheduler.resume(false);
        }
    }

    // The receiver's session, made again from its saved state when the idle sweep let it go: every control and queue
    // change from a player reaches it this one way.
    private TrackScheduler session(BlockPos pos, ServerLevel level) {
        return getPlayer(pos, level) == null ? null : getScheduler(pos, level);
    }

    // The same, for an add-on's control of a loaded receiver.
    public TrackScheduler wake(BlockPos pos, ServerLevel level) {
        return session(pos, level);
    }

    // A load made by the server itself, screened by the caller as play is.
    void loadForServer(@Nullable MinecraftServer server, String url, AudioLoadResultHandler handler) {
        fetch(server, reference(url, null), handler);
    }

    // Every fetch starts here.
    private void fetch(@Nullable MinecraftServer server, AudioReference reference, AudioLoadResultHandler handler) {
        if (!AudioManagerState.refusesFetch(server, handler)) playerManager.loadItem(reference, handler);
    }

    AudioPlayer createPlayer() {
        return playerManager.createPlayer();
    }

    public void handleQueueOp(BlockPos pos, QueueOpC2SPacket.Action action, long entryId, int target,
                              ServerPlayer player) {
        ServerLevel level = Players.level(player);
        // Play now from the queue takes over the current track as Skip does, so a reclaimed one is revived first.
        if (action == QueueOpC2SPacket.Action.PLAY_NOW) reviveIfNeeded(pos, level);
        TrackScheduler scheduler = session(pos, level);
        if (scheduler == null) return;
        switch (action) {
            case MOVE -> scheduler.moveEntry(entryId, target);
            case REMOVE -> offerUndo(level, pos, player,
                    scheduler.undoable(player.getUUID(), () -> scheduler.removeEntry(entryId)),
                    "chat.soundstage.queue.removed");
            case CLEAR -> offerUndo(level, pos, player, scheduler.undoable(player.getUUID(), scheduler::clearQueue),
                    "chat.soundstage.queue.cleared");
            case UNDO -> {
                QueueUndo.Outcome outcome = scheduler.undo(entryId, player.getUUID());
                ReceiverNotices.toPlayer(level, pos, player, PlayerText.of(switch (outcome) {
                    case RESTORED -> "chat.soundstage.queue.put_back";
                    case REFUSED -> "chat.soundstage.queue.undo_late";
                    case CHANGED -> "chat.soundstage.queue.undo_changed";
                    case GONE -> "chat.soundstage.queue.undo_late";
                }), outcome == QueueUndo.Outcome.RESTORED ? Severity.INFO : Severity.WARNING);
            }
            case PLAY_NOW -> {
                if (mayStartPlaying(scheduler, player)) scheduler.playNow(entryId, player.getUUID());
            }
        }
    }

    // Only the player who made the change is offered its Undo, and only on the page they have open.
    private static void offerUndo(ServerLevel level, BlockPos pos, ServerPlayer player, long token, String key) {
        if (token != 0) ReceiverNotices.offerUndo(level, pos, player, PlayerText.of(key), token);
    }

    public TrackScheduler getScheduler(BlockPos pos, ServerLevel level) {
        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        TrackScheduler scheduler = trackSchedulers.get(key);
        return scheduler != null && currentReceiver(key, scheduler) != null ? scheduler : null;
    }

    private TrackScheduler.Home home(ServerLevel level, BlockPos pos) {
        return new TrackScheduler.Home() {
            @Override
            public boolean registered(TrackScheduler scheduler) {
                return isRegisteredSession(level, pos, scheduler);
            }

            @Override
            public boolean current(TrackScheduler scheduler) {
                return isCurrentSession(level, pos, scheduler);
            }

            @Override
            public void onServerThread(Runnable task) {
                ServerTasks.post(level.getServer(), task);
            }
        };
    }

    boolean isCurrentSession(ServerLevel level, BlockPos pos, TrackScheduler scheduler) {
        return currentReceiver(sessionKey(level, pos), scheduler) != null;
    }

    boolean isRegisteredSession(ServerLevel level, BlockPos pos, TrackScheduler scheduler) {
        return trackSchedulers.get(sessionKey(level, pos)) == scheduler;
    }

    private IAudioReceiver currentReceiver(
            IdentityScopedKey<ServerLevel, BlockPos> key, TrackScheduler scheduler) {
        if (trackSchedulers.get(key) != scheduler) {
            return null;
        }
        IAudioReceiver receiver = ReceiverDirectory.receiver(key.scope(), key.local());
        return receiver != null && scheduler.ownsReceiver(receiver) ? receiver : null;
    }

    public void handleControl(BlockPos pos, SpeakerControlC2SPacket.Action action, String stringData, int intData,
                              long longData, ServerPlayer player) {
        ServerLevel level = Players.level(player);
        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        IAudioReceiver receiver = ReceiverDirectory.receiver(level, pos);
        if (receiver == null) {
            return;
        }
        Action asked = ControlLock.action(action);
        if (asked != null && !ReceiverActions.allow(level, pos, receiver, player, asked)) return;
        if (action == SpeakerControlC2SPacket.Action.TOGGLE_LOCK) {
            receiver.setLocked(!receiver.isLocked());
            ReceiverViews.changed(level, pos);
            return;
        }

        if (action == SpeakerControlC2SPacket.Action.SET_CROSSOVER) {
            if (SpeakerCrossovers.allowed(intData)) receiver.setCrossoverHz(intData);
            ReceiverViews.changed(level, pos);
            return;
        }

        TrackScheduler before = trackSchedulers.get(key);
        boolean wasPlaying = before != null && before.isActivelyPlaying();
        boolean revived = needsLiveTrack(action) && reviveIfNeeded(pos, level);

        TrackScheduler scheduler = session(pos, level);
        AudioPlayer audioPlayer = scheduler == null ? null : scheduler.getPlayer();
        if (audioPlayer != null) {
            switch (action) {
                case PLAY_PAUSE:
                    if (wasPlaying) {
                        audioPlayer.setPaused(true);
                    } else {
                        start(scheduler, player, revived);
                    }
                    receiver.setPlaying(scheduler.isActivelyPlaying());
                    scheduler.syncMetadata();
                    break;
                case SKIP:
                    if (!wasPlaying && !mayStartPlaying(scheduler, player)) break;
                    scheduler.clearFailedRun();
                    scheduler.skipTrack(player.getUUID());
                    scheduler.persistNow();
                    break;
                case SET_VOLUME:
                    setVolume(receiver, scheduler, intData);
                    break;
                case QUEUE:
                    int place = intData & PLACE_MASK;
                    String station = StationsLibrary.streamFor(stringData);
                    play(pos, station != null ? station : stringData, Players.level(player), player,
                            place == PLACE_NEXT || place == PLACE_NOW ? place : PLACE_END, longData);
                    break;
                case QUEUE_FOUND:
                    queueFound(pos, level, player, scheduler, stringData, longData);
                    break;
                case STOP:
                    offerUndo(level, pos, player, scheduler.undoable(player.getUUID(), scheduler::stop),
                            "chat.soundstage.queue.stopped_cleared");
                    scheduler.persistNow();
                    receiver.setPlaying(false);
                    break;
                case TOGGLE_LOOP:
                    setLoopMode(receiver, scheduler, (scheduler.getLoopMode() + 1) % 3);
                    break;
                case TOGGLE_SHUFFLE:
                    setShuffle(receiver, scheduler, !scheduler.isShuffle());
                    break;
                case SEEK:
                    seek(receiver, scheduler, longData);
                    break;
                case TOGGLE_PICTURE:
                    boolean pictureWas = receiver.isPictureEnabled();
                    receiver.setPictureEnabled(!pictureWas);
                    if (receiver.isPictureEnabled() != pictureWas) scheduler.replayForPicture();
                    else scheduler.syncMetadata();
                    break;
                case TOGGLE_LEVELLING:
                    receiver.setLevelling(!receiver.isLevelling());
                    scheduler.syncMetadata();
                    break;
                case CHOOSE_AUDIO:
                    if (!scheduler.chooseAudio(stringData)) {
                        ReceiverNotices.toPlayer(level, pos, player,
                                PlayerText.of("chat.soundstage.audio_track.missing"), Severity.REFUSED);
                    }
                    break;
                default:
                    break;
            }
        }
    }

    // A player's Play on a receiver that is not playing: the playing cap first, then the failure run cleared and the
    // track revived, resumed, or taken from the queue.
    private void start(TrackScheduler scheduler, ServerPlayer player, boolean revived) {
        if (!mayStartPlaying(scheduler, player)) return;
        scheduler.clearFailedRun();
        if (revived) {
            scheduler.unpause(player.getUUID());
        } else {
            scheduler.resume(true, player.getUUID());
        }
    }

    // Play pressed somewhere other than the receiver's page, as on a carried Mini; true when it now plays.
    public boolean pressPlay(BlockPos pos, ServerLevel level, ServerPlayer player) {
        boolean revived = reviveIfNeeded(pos, level);
        TrackScheduler scheduler = session(pos, level);
        IAudioReceiver receiver = ReceiverDirectory.receiver(level, pos);
        if (scheduler == null || receiver == null) return false;
        if (!scheduler.isActivelyPlaying()) start(scheduler, player, revived);
        receiver.setPlaying(scheduler.isActivelyPlaying());
        scheduler.syncMetadata();
        return scheduler.isActivelyPlaying();
    }

    public LiveStart startLive(ServerPlayer player, ReceiverKey key, String title, LiveFeed feed) {
        // A carried speaker takes no live audio: the add-on API lists only receivers placed in the world.
        if (ReceiverDirectory.carried(key)) return LiveStart.refused(LiveStart.Outcome.NO_RECEIVER);
        ServerLevel level = Players.level(player);
        if (!key.dimension().equals(ReceiverDirectory.dimension(level))) {
            return LiveStart.refused(LiveStart.Outcome.OUT_OF_RANGE);
        }
        BlockPos pos = new BlockPos(key.x(), key.y(), key.z());
        if (PortableAudio.isVirtualPos(pos)) return LiveStart.refused(LiveStart.Outcome.NO_RECEIVER);
        if (!IAudioReceiver.withinControlRange(player, pos)) return LiveStart.refused(LiveStart.Outcome.OUT_OF_RANGE);
        IAudioReceiver receiver = ReceiverDirectory.receiver(level, pos);
        if (receiver == null) return LiveStart.refused(LiveStart.Outcome.NO_RECEIVER);
        if (!ReceiverActions.allow(level, pos, receiver, player, Action.SHARE)) {
            return LiveStart.refused(LiveStart.Outcome.LOCKED);
        }
        if (!SoundSupport.available()) return LiveStart.refused(LiveStart.Outcome.UNAVAILABLE);
        reviveIfNeeded(pos, level);
        TrackScheduler scheduler = session(pos, level);
        if (scheduler == null) return LiveStart.refused(LiveStart.Outcome.NO_RECEIVER);
        if (!mayStartPlaying(scheduler, player)) return LiveStart.refused(LiveStart.Outcome.BUSY);
        LiveInputSession session = new LiveInputSession(player, level, pos, scheduler, feed);
        if (!LiveInputSessions.start(session, title, Start.by(StartCause.SHARE, player.getUUID()))) {
            return LiveStart.refused(LiveStart.Outcome.LOCKED);
        }
        scheduler.starter(player.getUUID());
        receiver.setPlaying(scheduler.isActivelyPlaying());
        LOGGER.info("Receiver at {} is playing audio shared by {}", pos, session.sharerName());
        return new LiveStart(LiveStart.Outcome.STARTED, session);
    }

    // On the receiver's open page, else the hotbar of the one player who started the track; nobody else hears it.
    public void notifyReceiver(BlockPos pos, ServerLevel level, TrackScheduler scheduler, PlayerText text,
                               Severity severity) {
        notifyReceiver(pos, level, scheduler, text, severity, null, 0);
    }

    private void notifyReceiver(BlockPos pos, ServerLevel level, TrackScheduler scheduler, ServerPlayer asker,
                                long request, PlayerText text, Severity severity) {
        notifyReceiver(pos, level, scheduler, text, severity, asker, request);
    }

    // The same line, answering the request numbered request of the player asker.
    private void notifyReceiver(BlockPos pos, ServerLevel level, TrackScheduler scheduler, PlayerText text,
                                Severity severity, ServerPlayer asker, long request) {
        ServerTasks.post(level.getServer(), () -> {
            if (currentReceiver(sessionKey(level, pos), scheduler) == null) return;
            ReceiverNotices.toViewers(level, pos, scheduler.starter(), text, severity, asker, request);
        });
    }

    public void broadcastToNearby(BlockPos pos, ServerLevel level, TrackScheduler scheduler,
                                  Consumer<ServerPlayer> action) {
        ServerTasks.post(level.getServer(), () -> {
            IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
            IAudioReceiver receiver = currentReceiver(key, scheduler);
            if (receiver == null) {
                return;
            }
            List<BlockPos> speakers = new ArrayList<>();
            for (MemberEntry member : receiver.members().members()) {
                if (member.audio()) speakers.add(BlockPos.of(member.pos()));
            }
            if (speakers.isEmpty()) {
                speakers.add(pos);
            }

            Set<ServerPlayer> notified = new HashSet<>();
            for (BlockPos speakerPos : speakers) {
                AABB aabb = new AABB(speakerPos).inflate(64.0D);
                for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, aabb)) {
                    if (notified.add(p)) {
                        action.accept(p);
                    }
                }
            }
        });
    }

    // The receiver's own controls, from its page or an add-on: saved on the block, and on its session when it has one.
    static void setVolume(IAudioReceiver receiver, @Nullable TrackScheduler scheduler, int percent) {
        int volume = Math.max(0, Math.min(IAudioReceiver.MAX_VOLUME, percent));
        if (scheduler != null) scheduler.getPlayer().setVolume(Math.min(volume, IAudioReceiver.LAVAPLAYER_MAX_VOLUME));
        receiver.setVolume(volume);
        if (scheduler != null) scheduler.syncMetadata();
    }

    // 0 plays on through the queue, 1 repeats the track, 2 puts each finished track back at the queue's end.
    static void setLoopMode(IAudioReceiver receiver, @Nullable TrackScheduler scheduler, int mode) {
        if (scheduler != null) scheduler.setLoopMode(mode);
        receiver.setLoopMode(mode);
        if (scheduler != null) scheduler.syncMetadata();
    }

    static void setShuffle(IAudioReceiver receiver, @Nullable TrackScheduler scheduler, boolean shuffle) {
        if (scheduler != null) scheduler.setShuffle(shuffle);
        receiver.setShuffle(shuffle);
        if (scheduler != null) scheduler.syncMetadata();
    }

    // Where the track went, clamped to its length.
    static long seek(IAudioReceiver receiver, TrackScheduler scheduler, long millis) {
        long position = scheduler.seek(Math.max(0L, millis));
        receiver.setCurrentTrackPosition(position);
        return position;
    }

    public static final int PLACE_END = SpeakerControlC2SPacket.PLACE_END;
    public static final int PLACE_NEXT = SpeakerControlC2SPacket.PLACE_NEXT;
    public static final int PLACE_NOW = SpeakerControlC2SPacket.PLACE_NOW;
    public static final int PLACE_MASK = SpeakerControlC2SPacket.PLACE_MASK;

    public void play(BlockPos pos, String url, ServerLevel level, ServerPlayer player) {
        play(pos, url, level, player, PLACE_END);
    }

    // A web link is read once, into the form every check and every fetch then uses; null when its host can't be read.
    static String read(String url) {
        if (!Link.isWebLink(url.strip())) return url;
        Link link = Link.parse(url);
        return link == null ? null : link.address();
    }

    // The screening every fetch made for a player passes first: the server's link policy and private-network hosts.
    static PlayerText refusal(String url) {
        if (url == null) return PlayerText.of(PrivateNetworkAccess.REFUSED_HOST_FORM);
        if (!SoundstageConfig.isUrlAllowed(url, identifier -> Addons.resolverFor(identifier) != null)) {
            return PlayerText.of("chat.soundstage.refused.url");
        }
        return null;
    }

    private static AudioReference reference(String url, ServerPlayer player) {
        boolean operator = player != null && IAudioReceiver.operator(player);
        return Addons.resolverFor(url) != null
                ? new AddonReference(url, Requesters.of(player))
                : PrivateNetworkAccess.reference(url, SoundstageConfig.get().allowPrivateNetworkHosts(), operator);
    }

    // A load that queues nothing, such as a search to pick from, screened as play is; the refusal, or null once asked.
    public PlayerText find(String typed, ServerPlayer player, AudioLoadResultHandler handler) {
        String url = read(typed);
        PlayerText refused = refusal(url);
        if (refused == null) fetch(Players.level(player).getServer(), reference(url, player), handler);
        return refused;
    }

    // Add all for a search: the tracks the player's last search for this receiver found, queued in order with no fetch.
    private void queueFound(BlockPos pos, ServerLevel level, ServerPlayer player, TrackScheduler scheduler,
                            String identifier, long request) {
        SearchLibrary.Kept kept = SearchLibrary.found(player.getUUID(), level.dimension(), pos.asLong(), identifier);
        if (kept == null) {
            ReceiverNotices.toPlayer(level, pos, player, request, PlayerText.of("chat.soundstage.queue.found_gone"),
                    Severity.REFUSED);
            return;
        }
        QueueAdmission admission = kept.admission(scheduler.queueSize(), SoundstageConfig.get().maxQueueSize(),
                SoundstageConfig.get().maxPlaylistTracks());
        if (admission.full()) {
            notifyReceiver(pos, level, scheduler, player, request,
                    PlayerText.of("chat.soundstage.queue.full", SoundstageConfig.get().maxQueueSize()),
                    Severity.REFUSED);
            return;
        }
        if (admission.available() == 0) return;
        if (startsReceiver(scheduler, PLACE_END) && !mayStartPlaying(scheduler, player)) return;
        List<AudioTrack> clones = new ArrayList<>();
        for (AudioTrack track : kept.toQueue(admission)) clones.add(track.makeClone());
        if (scheduler.queueAll(clones, player.getUUID()) == 0) return;
        scheduler.persistNow();
        if (admission.truncated()) {
            String words = identifier.substring(identifier.indexOf(':') + 1);
            notifyReceiver(pos, level, scheduler, player, request, PlayerText.of("chat.soundstage.queue.truncated",
                    admission.accepted(), admission.available(), PlayerText.plain(words)), Severity.WARNING);
        } else {
            ReceiverNotices.toPlayer(level, pos, player, request,
                    PlayerText.of("chat.soundstage.queue.added_many", admission.accepted()), Severity.INFO);
        }
    }

    public void play(BlockPos pos, String typed, ServerLevel level, ServerPlayer player, int placement) {
        play(pos, typed, level, player, placement, 0);
    }

    // request numbers the page's own request, so the lines answering it can say so; 0 for none.
    public void play(BlockPos pos, String typed, ServerLevel level, ServerPlayer player, int placement, long request) {
        load(pos, typed, level, player, placement, new PlayerReport(pos, level, player, request));
    }

    // The one way a link reaches a receiver, whoever asked; player is null when no player did.
    void load(BlockPos pos, String typed, ServerLevel level, @Nullable ServerPlayer player, int placement,
              LoadReport report) {
        String url = read(typed);
        PlayerText refused = SoundSupport.available() ? refusal(url) : PlayerText.of("chat.soundstage.server_no_sound");
        if (refused != null) {
            report.refused(refused);
            return;
        }

        IdentityScopedKey<ServerLevel, BlockPos> key = sessionKey(level, pos);
        TrackScheduler scheduler = session(pos, level);
        if (scheduler == null) {
            report.dropped("The receiver is not loaded");
            return;
        }

        // Asked again when the load lands: loads started together all pass here before any of them plays.
        if (player != null && startsReceiver(scheduler, placement) && !mayStartPlaying(scheduler, player)) {
            report.dropped("Too many receivers are playing");
            return;
        }

        Runnable settle = pendingLoads.tryAcquire(key);
        if (player != null) scheduler.starter(player.getUUID());
        if (settle == null) {
            report.refused(PlayerText.of("chat.soundstage.still_loading"));
            return;
        }

        try {
            startLoad(key, pos, url, level, player, scheduler, settle, placement, report);
        } catch (Throwable e) {
            settle.run();
            report.failed(e);
            throw e;
        }
    }

    private void startLoad(IdentityScopedKey<ServerLevel, BlockPos> key, BlockPos pos, String url,
                           ServerLevel level, @Nullable ServerPlayer player, TrackScheduler scheduler, Runnable settle,
                           int placement, LoadReport report) {
        boolean allowPrivate = SoundstageConfig.get().allowPrivateNetworkHosts();
        fetch(level.getServer(), reference(url, player),
                new AudioLoadResultHandler() {
            @Override
            public void trackLoaded(AudioTrack track) {
                settle.run();
                LoadReport.land(ServerTasks.of(level.getServer()), report, () -> {
                    if (currentReceiver(key, scheduler) == null) {
                        report.dropped("The receiver is no longer loaded");
                        return;
                    }
                    Landing landing = Landing.of(track, placement);
                    if (!landing.admitted(scheduler.queueSize(), SoundstageConfig.get().maxQueueSize())) {
                        report.notLoaded(scheduler,
                                PlayerText.of("chat.soundstage.queue.full", SoundstageConfig.get().maxQueueSize()));
                        return;
                    }
                    if (player != null && startsReceiver(scheduler, landing.placement())
                            && !mayStartPlaying(scheduler, player)) {
                        report.dropped("Too many receivers are playing");
                        return;
                    }
                    Start start = Start.by(report.cause(), player == null ? null : player.getUUID());
                    TrackScheduler.Landed landed;
                    if (landing.takesOver()) {
                        landed = scheduler.takeOver(track, start) ? TrackScheduler.Landed.PLAYING
                                : TrackScheduler.Landed.REFUSED;
                    } else if (placement == PLACE_END) {
                        landed = scheduler.land(track, start);
                    } else {
                        landed = scheduler.landNext(track, placement == PLACE_NOW, start);
                    }
                    scheduler.persistNow();
                    switch (landed) {
                        case QUEUED -> report.queued(track, placement);
                        case PLAYING -> report.playing(track);
                        case REFUSED -> report.dropped("A start gate refused it, or the receiver stopped");
                    }
                });
            }

            @Override
            public void playlistLoaded(AudioPlaylist playlist) {
                settle.run();
                LoadReport.land(ServerTasks.of(level.getServer()), report, () -> {
                    if (currentReceiver(key, scheduler) == null) {
                        report.dropped("The receiver is no longer loaded");
                        return;
                    }
                    if (playlist.getTracks().isEmpty()) {
                        report.dropped("The playlist is empty");
                        return;
                    }

                    AudioTrack selected = playlist.getSelectedTrack();
                    if (selected == null && playlist.isSearchResult()) {
                        selected = playlist.getTracks().get(0);
                    }

                    if (PlaylistPolicy.decide(url, playlist.isSearchResult(), selected != null)
                            == PlaylistPolicy.Decision.SELECTED_ONLY && selected != null) {
                        trackLoaded(selected);
                        return;
                    }

                    QueueAdmission admission = QueueAdmission.of(scheduler.queueSize(),
                            SoundstageConfig.get().maxQueueSize(), SoundstageConfig.get().maxPlaylistTracks(),
                            playlist.getTracks().size());

                    int[] order = PlaylistPolicy.order(admission.available(), playlist.getTracks().indexOf(selected));

                    if (admission.full()) {
                        report.notLoaded(scheduler,
                                PlayerText.of("chat.soundstage.queue.full", SoundstageConfig.get().maxQueueSize()));
                        return;
                    }

                    if (player != null && startsReceiver(scheduler, PLACE_END)
                            && !mayStartPlaying(scheduler, player)) {
                        report.dropped("Too many receivers are playing");
                        return;
                    }
                    Start start = Start.by(report.cause(), player == null ? null : player.getUUID());
                    List<AudioTrack> chosen = new ArrayList<>(admission.accepted());
                    for (int i = 0; i < admission.accepted(); i++) chosen.add(playlist.getTracks().get(order[i]));
                    if (!chosen.isEmpty() && scheduler.landAll(chosen, start) == 0) {
                        report.dropped("A start gate refused it, or the receiver stopped");
                        return;
                    }
                    scheduler.persistNow();

                    if (admission.truncated()) {
                        report.truncated(scheduler, chosen, admission.available(), playlist.getName());
                    } else {
                        report.queuedAll(chosen);
                    }
                });
            }

            @Override
            public void noMatches() {
                settle.run();
                LoadReport.land(ServerTasks.of(level.getServer()), report, () -> {
                    if (currentReceiver(key, scheduler) == null) {
                        report.dropped("The receiver is no longer loaded");
                        return;
                    }
                    LOGGER.warn("Receiver at {} found no source that could load {}", pos, LogText.withoutUrls(url));
                    report.notLoaded(scheduler, LoadFailureMessage.noMatches(url, SoundstageConfig.get().enableHttp()));
                });
            }

            @Override
            public void loadFailed(FriendlyException exception) {
                settle.run();
                LoadReport.land(ServerTasks.of(level.getServer()), report, () -> {
                    if (currentReceiver(key, scheduler) == null) {
                        report.dropped("The receiver is no longer loaded");
                        return;
                    }
                    // A link a player got wrong is one line; only an unexpected fault carries its stack.
                    if (exception.severity == FriendlyException.Severity.FAULT) {
                        LOGGER.warn("Receiver at {} failed to load {}", pos, LogText.withoutUrls(url), exception);
                    } else {
                        LOGGER.warn("Receiver at {} failed to load {}: {}", pos, LogText.withoutUrls(url),
                                LogText.withoutUrls(String.valueOf(exception.getMessage())));
                    }
                    String refused = PrivateNetworkAccess.messageFor(exception, allowPrivate);
                    String source = SourceKey.forUrl(url);
                    report.notLoaded(scheduler, refused != null ? PlayerText.of(refused)
                            : LoadFailureMessage.forPlayer(source, exception.getMessage()));
                    if (refused != null) return;
                    youtubeFailed(level.getServer(), source, exception.getMessage());

                    if (player != null && Players.level(player) == level && Players.isHost(player)
                            && LoadFailureMessage.looksLikeAuthFailure(source, exception.getMessage())
                            && YoutubeAccount.wantsSignIn(YoutubeAccount.Account.VR)) {
                        SoundstageCommand.triggerOAuthFlow(player.createCommandSourceStack(),
                                YoutubeAccount.Account.VR);
                    }
                });
            }
        });
    }

    // A load a player asked for is told to them: refusals and failures on the receiver's page, what was added to them.
    private final class PlayerReport implements LoadReport {
        private final BlockPos pos;
        private final ServerLevel level;
        private final @Nullable ServerPlayer player;
        private final long request;

        PlayerReport(BlockPos pos, ServerLevel level, @Nullable ServerPlayer player, long request) {
            this.pos = pos;
            this.level = level;
            this.player = player;
            this.request = request;
        }

        @Override
        public StartCause cause() {
            return StartCause.PLAYER;
        }

        @Override
        public void refused(PlayerText text) {
            if (player != null) ReceiverNotices.toPlayer(level, pos, player, request, text, Severity.REFUSED);
        }

        @Override
        public void notLoaded(TrackScheduler scheduler, PlayerText text) {
            notifyReceiver(pos, level, scheduler, player, request, text, Severity.REFUSED);
        }

        @Override
        public void dropped(String reason) {
        }

        @Override
        public void queued(AudioTrack track, int placement) {
            if (player == null) return;
            ReceiverNotices.toPlayer(level, pos, player, request, PlayerText.of(placement == PLACE_NEXT
                    ? "chat.soundstage.queue.added_next" : "chat.soundstage.queue.added",
                    PlayerText.plain(TrackText.title(track.getInfo()))), Severity.INFO);
        }

        @Override
        public void playing(AudioTrack track) {
        }

        @Override
        public void queuedAll(List<AudioTrack> tracks) {
            if (player == null || tracks.isEmpty()) return;
            ReceiverNotices.toPlayer(level, pos, player, request,
                    PlayerText.of("chat.soundstage.queue.added_many", tracks.size()), Severity.INFO);
        }

        @Override
        public void truncated(TrackScheduler scheduler, List<AudioTrack> tracks, int available, String name) {
            notifyReceiver(pos, level, scheduler, player, request, PlayerText.of("chat.soundstage.queue.truncated",
                    tracks.size(), available, PlayerText.plain(name)), Severity.WARNING);
        }
    }

    public List<AudioEncoder> encoders() {
        return List.copyOf(activeEncoders.values());
    }

    // The players hearing one receiver now, by its dimension and position.
    public List<UUID> listeners(ResourceKey<Level> dimension, BlockPos pos, long nowNanos) {
        MinecraftServer server = ReceiverDirectory.server();
        ServerLevel level = server == null ? null : server.getLevel(dimension);
        AudioEncoder encoder = level == null ? null : activeEncoders.get(sessionKey(level, pos));
        return encoder == null ? List.of() : encoder.listeners(nowNanos);
    }

    public int playingReceiverCount() {
        int playing = 0;
        for (TrackScheduler scheduler : trackSchedulers.values()) {
            if (scheduler.isActivelyPlaying()) playing++;
        }
        return playing;
    }

    private boolean underCap() {
        int cap = SoundstageConfig.get().maxPlayingReceivers();
        return cap <= 0 || playingReceiverCount() < cap;
    }

    // The cap decides whether a player's action sets a stopped receiver going, asked where that start happens.
    public boolean mayStartPlaying(TrackScheduler scheduler, ServerPlayer player) {
        if (scheduler.isActivelyPlaying() || underCap()) return true;
        scheduler.refuse(player, PlayerText.of("chat.soundstage.too_many_playing",
                SoundstageConfig.get().maxPlayingReceivers()));
        return false;
    }

    // A load that would set a stopped receiver going: onto no track, or played now over a paused one.
    private static boolean startsReceiver(TrackScheduler scheduler, int placement) {
        return !scheduler.isActivelyPlaying()
                && (scheduler.getPlayer().getPlayingTrack() == null || placement == PLACE_NOW);
    }

    private void cleanupIdlePlayers() {
        try {
            sweepIdlePlayers();
        } catch (Throwable t) {
            LOGGER.error("Idle sweep failed; it will run again at its next interval", t);
        }
    }

    private void sweepIdlePlayers() {
        long now = System.currentTimeMillis();
        for (IdentityScopedKey<ServerLevel, BlockPos> key : new ArrayList<>(activePlayers.keySet())) {
            AudioPlayer player = activePlayers.get(key);
            if (player == null) continue;

            IdleReclaim.Decision decision = idleDecision(key, player, now);

            if (decision == IdleReclaim.Decision.ACTIVE) {
                lastActiveMillis.put(key, now);
                continue;
            }
            if (decision == IdleReclaim.Decision.WAITING) continue;

            ServerLevel level = key.scope();
            if (level.getServer() != null) {
                ServerTasks.post(level.getServer(), () -> reclaimIfStillIdle(key, player));
            } else {
                reclaimIfStillIdle(key, player);
            }
        }
    }

    private void reclaimIfStillIdle(IdentityScopedKey<ServerLevel, BlockPos> key, AudioPlayer expectedPlayer) {
        if (activePlayers.get(key) != expectedPlayer) {
            return;
        }
        long now = System.currentTimeMillis();
        IdleReclaim.Decision current = idleDecision(key, expectedPlayer, now);
        if (current == IdleReclaim.Decision.ACTIVE) {
            lastActiveMillis.put(key, now);
            return;
        }
        if (current == IdleReclaim.Decision.RECLAIM) {
            removePlayer(key);
        }
    }

    // A pause the encoder made for a paused game is not idleness: the game resumes it, and nothing else would.
    private IdleReclaim.Decision idleDecision(IdentityScopedKey<ServerLevel, BlockPos> key, AudioPlayer player,
                                              long now) {
        long since = lastActiveMillis.computeIfAbsent(key, ignored -> now);
        AudioEncoder encoder = activeEncoders.get(key);
        boolean paused = player.isPaused() && (encoder == null || !encoder.pausedForServer());
        return IdleReclaim.decide(player.getPlayingTrack() != null, paused,
                ReceiverViews.isViewed(key.scope(), key.local()), since, now);
    }

    public YoutubeAudioSourceManager getYoutubeSource() {
        return sources.youtubeSource();
    }

    void refreshYoutube() {
        AudioSourceRegistry.refreshYoutube(sources, SoundstageConfig.get(), YoutubeVideoSourceManager::new);
    }

    // On the source's own thread, so a sign-in on Server settings asks nothing of Google on the server thread.
    public CompletableFuture<YoutubeSignIn.Outcome> signInYoutube(OauthClient account, String token) {
        return AudioSourceRegistry.signIn(sources, SoundstageConfig.get(), account, token);
    }

    public void signOutYoutube(OauthClient account) {
        AudioSourceRegistry.signOut(sources, account).whenComplete((done, failure) -> {
            if (failure != null) {
                LOGGER.warn("The YouTube source could not be signed out ({}): {}", account, failure.toString());
            }
        });
    }

    public boolean youtubeSignedIn(OauthClient account) {
        YoutubeAudioSourceManager source = getYoutubeSource();
        YoutubeOauth2Handler handler = source == null ? null : YoutubeSignIn.handler(source, account);
        return handler != null && handler.hasAccessToken();
    }
}
