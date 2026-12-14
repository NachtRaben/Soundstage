package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.network.NetworkHandler;
import com.nachtraben.soundstage.audio.media.PictureCopies;
import com.nachtraben.soundstage.hive365.ServerVotes;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.TrackDuration;
import com.nachtraben.soundstage.core.video.BandwidthRule;
import com.nachtraben.soundstage.core.video.CueSink;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.hive365.StationNowPlaying;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.ParameterSets;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.PictureSlots;
import com.nachtraben.soundstage.core.video.PictureStepMemory;
import com.nachtraben.soundstage.core.video.QuietLog;
import com.nachtraben.soundstage.core.video.SlowRetry;
import com.nachtraben.soundstage.core.video.StallLog;
import com.nachtraben.soundstage.core.video.PictureWire;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.core.video.SubtitleCue;
import com.nachtraben.soundstage.core.video.SubtitleRecall;
import com.nachtraben.soundstage.core.video.SubtitleShares;
import com.nachtraben.soundstage.core.video.SubtitleViewers;
import com.nachtraben.soundstage.core.video.SurroundBuffer;
import com.nachtraben.soundstage.core.video.UploadCap;
import com.nachtraben.soundstage.core.video.Watching;
import com.nachtraben.soundstage.core.video.VideoAccessUnit;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoRelayState;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.ViewerBacklog;
import com.nachtraben.soundstage.core.video.ViewerLink;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.hive365.HiveListsFeed;
import com.nachtraben.soundstage.network.DisplayInfoS2CPacket;
import com.nachtraben.soundstage.network.PlayStateS2CPacket;
import com.nachtraben.soundstage.network.SubtitleOptionsS2CPacket;
import com.nachtraben.soundstage.network.SubtitlePacket;
import com.nachtraben.soundstage.network.SubtitlePicturePacket;
import com.nachtraben.soundstage.network.VideoMarkS2CPacket;
import com.nachtraben.soundstage.network.VideoNoticeS2CPacket;
import com.nachtraben.soundstage.network.VideoPacket;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.network.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class VideoRelay {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final long PARK_NANOS = 20_000_000L;
    // Without a screen a turn only looks for one being linked; a new track wakes the relay at once.
    private static final long IDLE_PARK_NANOS = 250_000_000L;

    private static final PictureSlots PLACES = new PictureSlots();

    private static final PictureAdmission ADMISSION =
            new PictureAdmission(PictureCopies.pressure());

    private static final PictureAdmission.Room ROOM = PictureCopies.room();

    // A replay's clone asks for its picture place a moment after the replay; the place is kept that long, no longer.
    static final long CARRY_NANOS = 10_000_000_000L;

    private final Object placeLock = new Object();
    private boolean placesClosed;
    private PictureAdmission.Kind lastAnswer;
    private long placeTakenNanos;
    private AudioTrack carryFrom;
    private boolean carrying;
    private TrackSink carriedTo;
    private long carryUntilNanos;
    // A replayed track keeps the schedule its given-up picture tries again on; any other track starts afresh.
    private SlowRetry carriedRetry;

    private final ServerLevel level;
    private final BlockPos pos;
    private final List<BlockPos> screens;
    private final VideoRelayState<ServerPlayer> state;
    private final Map<UUID, ServerPlayer> watcherPlayers = new HashMap<>();
    private final Thread thread;
    private volatile boolean running;
    private final SurroundBuffer surround =
            new SurroundBuffer();

    private long deliveryFailures;
    private long pollFailures;
    private boolean tooLargeReported;
    private long tooLargeSeen;
    private volatile boolean hadScreens;
    private List<BlockPos> targetScreens = List.of();
    private final PictureStepMemory steps;
    private final Set<ServerPlayer> subtitleOptionsTold = new HashSet<>();
    private final SubtitleViewers<UUID> subtitleViewers;
    private final Set<UUID> subtitleAudience = new HashSet<>();
    private final Set<SubtitleShares> runShares = Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile boolean subtitlesDirty;
    private final Delivery delivery = new Delivery();
    private final SubtitlePictureSender pictureCues = new SubtitlePictureSender();
    private int languageEpochSeen;
    private TrackSink subtitlesFor;
    private SubtitleSource sourceFor;

    private volatile TrackSink currentSink;
    private volatile VideoStream startStream = VideoStream.H264;
    private volatile int startWidth;
    private volatile int startHeight;
    private volatile boolean passing;
    private volatile boolean named;
    private volatile String forcedCopyFor;
    private static final String FORCED_COPY_REASON = "a picture sent as it is was larger than one video packet carries";
    // Kept while a player steps out of range, so coming back neither repeats the notice nor logs it again.
    private final Map<UUID, VideoNoticeS2CPacket.Notice> noticesTold = new ConcurrentHashMap<>();
    private static final Set<VideoRelay> LIVE = ConcurrentHashMap.newKeySet();
    private String lastPassText;
    private boolean lastPassPasses;
    private final String stallName;
    private Passthrough.Decision lastDecision;

    private static final long FAILURE_LOG_NANOS = 60_000_000_000L;
    private static final QuietLog<UUID> FAILURE_LOG = new QuietLog<>(FAILURE_LOG_NANOS);

    public static void forgetPlayer(UUID player) {
        SubtitlePictureSender.forget(player);
        FAILURE_LOG.forgetIf(player::equals);
        for (VideoRelay relay : LIVE) relay.noticesTold.remove(player);
    }

    public void viewerFailed(ServerPlayer player, int generation, String reason) {
        TrackSink sink = currentSink;
        if (sink == null || !passing || generation != state.generation() || !isWatcher(player)) return;
        long skipped = FAILURE_LOG.tryLog(player.getUUID(), System.nanoTime());
        if (skipped >= 0) {
            LOGGER.info("{} could not decode the picture receiver {} sends as it is ({}); their "
                    + "display shows the card, and no copy is made for them.{}", player.getScoreboardName(),
                    pos.toShortString(), plain(reason),
                    skipped > 0 ? " " + skipped + " more reports since the last line are not logged." : "");
        }
    }

    private static String plain(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(Character.isISOControl(c) ? ' ' : c);
        }
        return out.toString();
    }

    private boolean isWatcher(ServerPlayer player) {
        synchronized (watcherPlayers) {
            return watcherPlayers.containsKey(player.getUUID());
        }
    }

    // Counted watchers only: a player looking elsewhere, kept, or looking for under two seconds does not decide the
    // picture's form.
    private List<VideoCapabilities> viewerCapabilities() {
        List<ServerPlayer> counted = new ArrayList<>();
        long nowNanos = System.nanoTime();
        synchronized (watcherPlayers) {
            for (Map.Entry<UUID, ServerPlayer> watcher : watcherPlayers.entrySet()) {
                if (state.counted(watcher.getKey(), nowNanos)) counted.add(watcher.getValue());
            }
        }
        List<VideoCapabilities> capabilities = new ArrayList<>(counted.size());
        for (ServerPlayer viewer : counted) {
            if (!viewer.hasDisconnected()) capabilities.add(ViewerCapabilities.of(viewer));
        }
        return capabilities;
    }

    // The watchers the picture is sent to, kept and new ones included, as the bandwidth is what is really sent: a
    // viewer whose own connection fell behind is not, for now.
    private int receiving() {
        int count = 0;
        synchronized (watcherPlayers) {
            for (UUID id : watcherPlayers.keySet()) {
                if (!PlayerConnections.held(id, this)) count++;
            }
        }
        return count;
    }

    // A game that reported what it decodes is sent only the pictures it can show, though it still decides the form.
    private boolean decodesSent(ServerPlayer viewer) {
        VideoCapabilities capabilities = ViewerCapabilities.of(viewer);
        return !capabilities.counts() || capabilities.decodes(startStream, startWidth, startHeight);
    }

    // What each viewer may be sent: a player's limit, and a share of what the server's cap leaves this receiver.
    private Passthrough.Budget budget() {
        int playerKbps = SoundstageConfig.get().maxPlayerKbps();
        long available = UploadCap.SERVER.availableBits(this);
        int viewers = Math.max(1, receiving());
        long kbps = BandwidthRule.perViewerKbps(playerKbps, available < 0 ? -1 : available / 1000, viewers);
        boolean capped = available >= 0 && (playerKbps <= 0 || available / 1000 / viewers < playerKbps);
        return new Passthrough.Budget(kbps * 1000, capped);
    }
    private volatile long keyframeMillis = Long.MIN_VALUE;

    private final BooleanSupplier wantsPicture;

    private record DisplaySnapshot(int generation, String title, String author, @Nullable String artworkUrl,
                                    long durationMillis, boolean stream, boolean pictureExpected,
                                    NoPictureReason reason, @Nullable TrackSink sink,
                                    @Nullable StationNowPlaying station) {
        DisplaySnapshot withoutPicture(int newGeneration, NoPictureReason why) {
            return new DisplaySnapshot(newGeneration, title, author, artworkUrl, durationMillis, stream, false, why,
                    sink, station);
        }

        DisplaySnapshot pictureComing(int newGeneration, boolean expected) {
            return new DisplaySnapshot(newGeneration, title, author, artworkUrl, durationMillis, stream, expected,
                    NoPictureReason.NONE, sink, station);
        }
    }

    private final AtomicReference<DisplaySnapshot> currentDisplay =
            new AtomicReference<>();
    // Shared by every relay: a player who kept an older session's info still takes a new session's first one.
    private static final AtomicInteger DISPLAY_GENERATIONS = new AtomicInteger();
    private DisplaySnapshot lastSentDisplay;
    private final Set<ServerPlayer> displayInfoTold = new HashSet<>();
    private volatile Supplier<PlayState> playState = () -> PlayState.PAUSED;
    private volatile LongSupplier heldPosition = () -> -1;
    private PlayStateS2CPacket lastSentPlay;
    private final Set<ServerPlayer> playTold = new HashSet<>();

    // A seek's target stands until the sound at or past it plays: the sound may start past it, at a keyframe.
    private long reportedPosition(AudioTrack track) {
        long held = heldPosition.getAsLong();
        return held >= 0 ? held : track.getPosition();
    }

    public void followPlay(Supplier<PlayState> state, LongSupplier held) {
        playState = state;
        heldPosition = held;
    }

    private final BooleanSupplier playerPaused;
    private final PictureAdmission admission;

    private VideoRelay(AudioPlayer player, ServerLevel level, BlockPos pos, List<BlockPos> screens,
                        BooleanSupplier wantsPicture,
                        SubtitleChoice.Memory viewerChoices, PictureStepMemory steps, PictureAdmission admission) {
        this.admission = admission;
        this.subtitleViewers = new SubtitleViewers<>(viewerChoices);
        this.steps = steps;
        this.level = level;
        this.pos = pos.immutable();
        this.screens = screens;
        this.wantsPicture = wantsPicture;
        this.playerPaused = player::isPaused;
        this.state = new VideoRelayState<>(VideoPacket.MAX_DATA, player::isPaused, ServerPlayer::getUUID);
        this.state.gate(delivery);
        this.thread = DaemonThreads.create("Soundstage-Video-" + this.pos.toShortString(), this::relay);
        this.stallName = "receiver " + this.pos.toShortString();
    }

    public static @Nullable VideoRelay forReceiver(AudioPlayer player, ServerLevel level, BlockPos pos,
                                                   @Nullable IAudioReceiver receiver) {
        return receiver instanceof ReceiverBlockEntity withScreens
                ? new VideoRelay(player, level, pos, withScreens.getScreens(),
                        () -> SoundstageConfig.get().enableVideo() && withScreens.isPictureEnabled(),
                        withScreens.viewerSubtitles(), withScreens.pictureSteps(), ADMISSION)
                : null;
    }

    public SurroundBuffer surround() {
        return surround;
    }

    public void start() {
        running = true;
        LIVE.add(this);
        thread.start();
    }

    public void stop() {
        running = false;
        LIVE.remove(this);
        synchronized (placeLock) {
            placesClosed = true;
            carrying = false;
            carriedTo = null;
            PLACES.release(this);
        }
        if (thread.getState() == Thread.State.NEW) {
            state.close(new ArrayList<>());
            forgetShares();
            return;
        }
        LockSupport.unpark(thread);
    }

    // After the relay's last turn and its last sends, which would otherwise put its share back once forgotten.
    private void forgetShares() {
        PlayerConnections.forgetReceiver(this);
        UploadCap.SERVER.forget(this);
    }

    public void attach(AudioTrack track, @Nullable String artworkUrl) {
        // A copy forced for one track holds while it replays, not for whatever the receiver plays next.
        if (forcedCopyFor != null && !forcedCopyFor.equals(track.getIdentifier())) forcedCopyFor = null;
        SlowRetry retry = takeCarriedRetry();
        TrackSink sink = track instanceof VideoCapableTrack ? new TrackSink(track, retry) : null;
        boolean pictureExpected = sink != null && wantsPicture.getAsBoolean();
        hadScreens = !screens.isEmpty();
        AudioTrackInfo info = track.getInfo();
        long duration = TrackDuration.reported(track.getDuration());
        currentDisplay.set(new DisplaySnapshot(DISPLAY_GENERATIONS.incrementAndGet(),
                info.title, info.author, artworkUrl, duration, info.isStream, pictureExpected, NoPictureReason.NONE,
                sink, null));
        if (sink == null) {
            dropPlace();
            state.endPicture();
        } else {
            VideoCapableTrack video = (VideoCapableTrack) track;
            video.setPictureTarget(pictureTarget());
            state.attach(track, () -> reportedPosition(track));
            synchronized (placeLock) {
                currentSink = sink;
                if (carrying) {
                    carrying = false;
                    carriedTo = sink;
                    carryUntilNanos = System.nanoTime() + CARRY_NANOS;
                }
            }
            video.setVideoSink(sink);
        }
        LockSupport.unpark(thread);
    }

    // A station's song changed under the same stream: the displays get the new song, the picture is untouched.
    public void station(StationNowPlaying now, String artworkUrl) {
        currentDisplay.updateAndGet(d -> d == null ? null : new DisplaySnapshot(
                DISPLAY_GENERATIONS.incrementAndGet(), now.title(), now.artist(),
                artworkUrl == null || artworkUrl.isEmpty() ? null : artworkUrl, now.durationMillis(), true,
                d.pictureExpected(), d.reason(), d.sink(), now));
    }

    // A new reason replaces an older one, but a bare "no picture" never wipes the reason already given.
    private void noPictureComing(TrackSink sink, NoPictureReason reason) {
        DisplaySnapshot display = currentDisplay.get();
        if (display == null || display.sink() != sink) return;
        boolean newReason = reason != NoPictureReason.NONE && reason != display.reason();
        if (!display.pictureExpected() && !newReason) return;
        NoPictureReason why = reason == NoPictureReason.NONE ? display.reason() : reason;
        currentDisplay.compareAndSet(display,
                display.withoutPicture(DISPLAY_GENERATIONS.incrementAndGet(), why));
    }

    // A picture is being made again: the displays wait for it with no reason given, and are watched again.
    private void pictureComing(TrackSink sink) {
        DisplaySnapshot display = currentDisplay.get();
        if (display == null || display.sink() != sink) return;
        boolean expected = display.pictureExpected() || wantsPicture.getAsBoolean();
        if (expected == display.pictureExpected() && display.reason() == NoPictureReason.NONE) return;
        currentDisplay.compareAndSet(display, display.pictureComing(DISPLAY_GENERATIONS.incrementAndGet(),
                expected));
    }

    public void detach(AudioTrack track, boolean reclaimed) {
        if (track instanceof VideoCapableTrack video) video.setVideoSink(null);
        if (!keepPlaceFor(track)) dropPlace();
        state.detach(track, reclaimed);
        if (!reclaimed) currentDisplay.set(null);
    }

    public void carryPlace(@Nullable AudioTrack from) {
        synchronized (placeLock) {
            carryFrom = from;
        }
    }

    private boolean keepPlaceFor(AudioTrack track) {
        synchronized (placeLock) {
            boolean replayed = track != null && track == carryFrom;
            TrackSink leaving = currentSink;
            carriedRetry = replayed && leaving != null ? leaving.retry : null;
            boolean keep = replayed && !placesClosed && PLACES.holds(this);
            carryFrom = null;
            if (!keep) return false;
            currentSink = null;
            carrying = true;
            carriedTo = null;
            carryUntilNanos = System.nanoTime() + CARRY_NANOS;
            return true;
        }
    }

    private SlowRetry takeCarriedRetry() {
        synchronized (placeLock) {
            SlowRetry kept = carriedRetry;
            carriedRetry = null;
            return kept != null ? kept : new SlowRetry();
        }
    }

    void expireCarriedPlace(long nowNanos) {
        synchronized (placeLock) {
            if ((!carrying && carriedTo == null) || nowNanos - carryUntilNanos < 0) return;
            carrying = false;
            carriedTo = null;
            PLACES.release(this);
        }
        LOGGER.debug("Receiver {} gives back the picture place its replayed track did not take up.",
                pos.toShortString());
    }

    public void seeking(AudioTrack track) {
        keyframeMillis = Long.MIN_VALUE;
        if (track instanceof VideoCapableTrack video) video.setPictureTarget(pictureTarget());
        state.seeking(track);
    }

    private void dropPlace() {
        synchronized (placeLock) {
            currentSink = null;
            carrying = false;
            carriedTo = null;
            PLACES.release(this);
        }
    }

    // A viewer's own choice: it changes only what that viewer is sent, so no lock applies, but only a viewer the
    // relay would send subtitles to may make one.
    public boolean chooseSubtitles(ServerPlayer player, String choice) {
        TrackSink sink = currentSink;
        if (!running || sink == null || !sink.offersSubtitles() || !audience().contains(player)) return false;
        UUID id = player.getUUID();
        boolean changed = subtitleViewers.language(id, SubtitleLanguages.of(player));
        changed |= subtitleViewers.choose(id, sink.identifier(), choice);
        if (changed) subtitlesDirty = true;
        return true;
    }

    // A keep never starts pictures; viewing starts them only for a player in the audience.
    public void watch(ServerPlayer player, Watching watching) {
        if (!running) return;
        UUID id = player.getUUID();
        synchronized (watcherPlayers) {
            if (watching.sent() && watcherPlayers.containsKey(id)) {
                watcherPlayers.put(id, player);
                PlayerConnections.track(player);
                state.watch(id, watching, System.nanoTime());
                return;
            }
        }
        if (watching == Watching.KEPT || watching == Watching.VIEWING && !audience().contains(player)) return;
        if (watching == Watching.VIEWING) PlayerConnections.track(player);
        synchronized (watcherPlayers) {
            if (watching == Watching.VIEWING) watcherPlayers.put(id, player);
            else watcherPlayers.remove(id);
            state.watch(id, watching, System.nanoTime());
        }
    }

    public void endPicture() {
        dropPlace();
        state.endPicture();
        currentDisplay.set(null);
    }

    private PictureSize.Target pictureTarget() {
        if (screens.isEmpty()) return PictureSize.Target.of(List.of());
        Set<PictureSize.Display> displays = new LinkedHashSet<>();
        for (BlockPos screen : screens) ScreenDisplays.displayFor(level, screen).ifPresent(displays::add);
        return displays.isEmpty() ? PictureSize.Target.UNKNOWN : PictureSize.Target.of(List.copyOf(displays));
    }

    private void relay() {
        List<VideoRelayState.Send<ServerPlayer>> sends = new ArrayList<>();
        while (running) {
            long turnNanos = System.nanoTime();
            try {
                sends.clear();
                Collection<ServerPlayer> near = audience();
                forgetDepartedWatchers(near);
                expireCarriedPlace(System.nanoTime());
                state.poll(System.nanoTime(), state.wantsAudience() ? near : List.<ServerPlayer>of(), sends);
                deliver(sends);
                pollSubtitles(near);
                sendMarks(near);
                tellLinks(sends);
                UploadCap.SERVER.sending(this, state.wantsAudience()
                        ? state.liveBytesPerSecond() * 8 * receiving() : 0);
                reportTooLarge();
                noticeScreens();
                pollDisplayInfo(near);
                StallLog.waited("video relay turn", stallName, "its send loop",
                        (System.nanoTime() - turnNanos) / 1_000_000L);
            } catch (RuntimeException e) {
                if (pollFailures++ == 0) {
                    LOGGER.error("Video relay for receiver {} failed; it carries on, and later failures are "
                            + "counted, not logged", pos, e);
                }
            }
            LockSupport.parkNanos(screens.isEmpty() ? IDLE_PARK_NANOS : PARK_NANOS);
        }
        sends.clear();
        state.close(sends);
        synchronized (watcherPlayers) {
            watcherPlayers.clear();
        }
        deliver(sends);
        closeDisplayInfo();
        closeSubtitleOptions();
        closeRunShares();
        forgetShares();
        long tooLarge = state.tooLargeUnits();
        long shed = state.shedUnits();
        if (tooLarge > 0 || shed > 0 || deliveryFailures > 0 || pollFailures > 0) {
            LOGGER.info("Video relay for receiver {} stopped: {} pictures too large to send, {} shed "
                            + "from a full queue, {} failed deliveries, {} failed polls",
                    pos.toShortString(), tooLarge, shed, deliveryFailures, pollFailures);
        }
    }

    // A stopped receiver's audience empties before the relay sees it, so those leaving are told to drop the track.
    private void clearDeparted(Collection<ServerPlayer> near) {
        if (lastSentDisplay == null) return;
        DisplayInfoS2CPacket clear = DisplayInfoS2CPacket.clear(pos, lastSentDisplay.generation());
        for (ServerPlayer player : displayInfoTold) {
            if (!near.contains(player) && !player.hasDisconnected()) sendDisplayInfo(clear, player);
        }
    }

    // A player who left the audience, by a portal too, clears what it was told and is told again on coming back.
    private void forgetDepartedWatchers(Collection<ServerPlayer> near) {
        clearDeparted(near);
        displayInfoTold.removeIf(player -> !near.contains(player));
        playTold.removeIf(player -> !near.contains(player));
        subtitleOptionsTold.removeIf(player -> !near.contains(player));
        synchronized (watcherPlayers) {
            Iterator<Map.Entry<UUID, ServerPlayer>> it = watcherPlayers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, ServerPlayer> watcher = it.next();
                ServerPlayer player = watcher.getValue();
                if (player.hasDisconnected() || player.level() != level || !near.contains(player)) {
                    it.remove();
                    state.forgetWatcher(watcher.getKey(), System.nanoTime());
                }
            }
        }
    }

    private Collection<ServerPlayer> audience() {
        if (screens.isEmpty()) return List.of();
        Set<ServerPlayer> near = NetworkHandler.watchers(level, pos);
        near.removeIf(player -> player.hasDisconnected() || player.level() != level);
        return near;
    }

    private void pollDisplayInfo(Collection<ServerPlayer> watching) {
        DisplaySnapshot snapshot = currentDisplay.get();
        if (snapshot == null) {
            closeDisplayInfo();
            return;
        }
        if (lastSentDisplay == null || lastSentDisplay.generation() != snapshot.generation()) {
            displayInfoTold.clear();
            lastSentDisplay = snapshot;
        }
        for (ServerPlayer player : watching) {
            if (displayInfoTold.add(player)) {
                sendDisplayInfo(new DisplayInfoS2CPacket(pos, snapshot.generation(), snapshot.title(),
                        snapshot.author(), snapshot.artworkUrl(), snapshot.durationMillis(),
                        snapshot.stream(), snapshot.pictureExpected(), false, snapshot.reason(), snapshot.station(),
                        ServerVotes.serverName()), player);
            }
        }
        if (snapshot.station() != null) HiveListsFeed.watching(snapshot.station().stationId(), watching);
        tellPlayState(watching);
    }

    private void tellPlayState(Collection<ServerPlayer> watching) {
        PlayStateS2CPacket play = new PlayStateS2CPacket(pos, playState.get(), heldPosition.getAsLong());
        if (!play.equals(lastSentPlay)) {
            lastSentPlay = play;
            playTold.clear();
        }
        for (ServerPlayer player : watching) {
            if (!playTold.add(player)) continue;
            try {
                Network.sendToPlayer(player, play);
            } catch (RuntimeException e) {
                deliveryFailures++;
            }
        }
    }

    private void closeDisplayInfo() {
        if (lastSentDisplay == null) return;
        DisplayInfoS2CPacket clear = DisplayInfoS2CPacket.clear(pos, lastSentDisplay.generation());
        for (ServerPlayer player : displayInfoTold) {
            sendDisplayInfo(clear, player);
        }
        displayInfoTold.clear();
        lastSentDisplay = null;
        playTold.clear();
        lastSentPlay = null;
    }

    // Recomputed when something changed: a choice, a language, the track or who is near, never every poll.
    private void pollSubtitles(Collection<ServerPlayer> near) {
        TrackSink sink = currentSink;
        SubtitleSource source = sink == null ? null : sink.subtitleSource;
        if (source == null) {
            if (subtitlesFor == null && sourceFor == null) return;
            closeSubtitleOptions();
            closeRunShares();
            subtitlesFor = null;
            sourceFor = null;
            return;
        }
        Set<UUID> ids = new HashSet<>();
        for (ServerPlayer player : near) ids.add(player.getUUID());
        int epoch = SubtitleLanguages.epoch();
        boolean newRun = sink != subtitlesFor || source != sourceFor;
        if (sink != subtitlesFor) {
            closeRunShares();
            runShares.add(sink.shares);
            subtitlesFor = sink;
        }
        if (newRun) {
            subtitleViewers.clearOptions();
            sourceFor = source;
        }
        if (newRun || subtitlesDirty || epoch != languageEpochSeen || !ids.equals(subtitleAudience)) {
            subtitlesDirty = false;
            boolean relanguage = epoch != languageEpochSeen;
            languageEpochSeen = epoch;
            subtitleAudience.clear();
            subtitleAudience.addAll(ids);
            subtitleViewers.retain(ids);
            Map<SubtitleShares, Map<UUID, String>> wanted = new IdentityHashMap<>();
            wanted.put(sink.shares, new HashMap<>());
            for (ServerPlayer player : near) {
                UUID id = player.getUUID();
                if (!subtitleViewers.knowsLanguage(id)) {
                    subtitleViewers.language(id, SubtitleLanguages.of(player));
                } else if (relanguage) {
                    String told = SubtitleLanguages.told(id);
                    if (told != null) subtitleViewers.language(id, told);
                }
                String key = subtitleViewers.resolve(id, sink.identifier(), source.options(), source::autoKey);
                SubtitleShares shares = sharesFor(sink, id);
                if (key != null) wanted.computeIfAbsent(shares, unused -> new HashMap<>()).put(id, key);
                SubtitleOptionsS2CPacket packet = sink.optionsPacket(pos, subtitleViewers.choice(id),
                        subtitleViewers.autoKey(id));
                if (subtitleViewers.optionsChanged(id, packet)) {
                    subtitleOptionsTold.add(player);
                    sendSubtitleOptions(packet, player);
                }
            }
            for (Map.Entry<SubtitleShares, Map<UUID, String>> entry : wanted.entrySet()) {
                entry.getKey().wantBy(entry.getValue());
                runShares.add(entry.getKey());
            }
        }
        long now = System.nanoTime();
        for (SubtitleShares shares : runShares) shares.settle(now);
    }

    private SubtitleShares sharesFor(TrackSink sink, UUID viewer) {
        return sink.shares;
    }

    private void closeRunShares() {
        for (SubtitleShares shares : runShares) shares.close();
        runShares.clear();
    }

    private void closeSubtitleOptions() {
        subtitleViewers.clearOptions();
        if (subtitleOptionsTold.isEmpty()) return;
        SubtitleOptionsS2CPacket clear = SubtitleOptionsS2CPacket.clear(pos);
        for (ServerPlayer player : subtitleOptionsTold) sendSubtitleOptions(clear, player);
        subtitleOptionsTold.clear();
    }

    private void sendSubtitleOptions(SubtitleOptionsS2CPacket packet, ServerPlayer player) {
        try {
            Network.sendToPlayer(player, packet);
        } catch (RuntimeException e) {
            if (deliveryFailures++ == 0) {
                LOGGER.error("Subtitle options delivery for receiver {} failed; later failures are counted, "
                        + "not logged", pos, e);
            }
        }
    }

    private void sendDisplayInfo(DisplayInfoS2CPacket packet, ServerPlayer player) {
        try {
            Network.sendToPlayer(player, packet);
        } catch (RuntimeException e) {
            if (deliveryFailures++ == 0) {
                LOGGER.error("Display info delivery for receiver {} failed; later failures are counted, "
                        + "not logged", pos, e);
            }
        }
    }

    // The packets one send takes: a start names the stream being passed on, if any; a picture over what a connection
    // carries in one packet goes in pieces.
    static List<VideoPacket> packetsFor(BlockPos pos, VideoRelayState.Send<?> send, @Nullable VideoStream passing,
                                        int width, int height) {
        return switch (send.kind()) {
            case START -> List.of(VideoPacket.start(pos, send.generation(), width, height, passing));
            case FRAME -> VideoPacket.frames(pos, send.generation(), send.millis(), send.flag(), send.data());
            case CLOCK -> List.of(VideoPacket.clock(pos, send.generation(), send.millis(), send.flag()));
            case STOP -> List.of(VideoPacket.stop(pos, send.generation()));
        };
    }

    // A start names the stream and size the relay was last told of, so a viewer reserves memory for that picture.
    List<VideoPacket> packetsFor(VideoRelayState.Send<?> send) {
        return packetsFor(pos, send, named ? startStream : null, startWidth, startHeight);
    }

    private void deliver(List<VideoRelayState.Send<ServerPlayer>> sends) {
        long nowNanos = System.nanoTime();
        pictureCues.newTurn();
        for (VideoRelayState.Send<ServerPlayer> send : sends) {
            List<VideoPacket> packets = packetsFor(send);
            if (send.kind() == VideoRelayState.Kind.FRAME) {
                ServerActivity.SERVER.pictureSent((long) send.data().length * send.to().size());
            }
            for (ServerPlayer player : send.to()) {
                try {
                    if (send.kind() == VideoRelayState.Kind.FRAME) {
                        PlayerConnections.picturesSent(player, this, send.data().length, nowNanos);
                    }
                    for (VideoPacket packet : packets) Network.sendToPlayer(player, packet);
                } catch (RuntimeException e) {
                    if (deliveryFailures++ == 0) {
                        LOGGER.error("Video delivery for receiver {} failed; later failures are counted, not "
                                + "logged", pos, e);
                    }
                }
            }
            deliverSubtitles(send);
        }
    }

    // Behind the pictures just sent, so a player's echo of it says their game has read them.
    private void sendMarks(Collection<ServerPlayer> near) {
        long nowNanos = System.nanoTime();
        for (ServerPlayer player : near) {
            long marker = PlayerConnections.mark(player, nowNanos);
            if (marker == ViewerBacklog.NO_MARK) continue;
            try {
                Network.sendToPlayer(player, new VideoMarkS2CPacket(marker));
            } catch (RuntimeException e) {
                if (deliveryFailures++ == 0) {
                    LOGGER.error("Video marker delivery for receiver {} failed; later failures are counted, not logged",
                            pos, e);
                }
            }
        }
    }

    private static final long SUBTITLE_WINDOW_MILLIS = 10_000;

    // Each viewer has their own cues and cursor: one viewer's change never resets what another is shown.
    private void deliverSubtitles(VideoRelayState.Send<ServerPlayer> send) {
        if (send.to().isEmpty()) return;
        if (send.kind() == VideoRelayState.Kind.START) {
            for (ServerPlayer player : send.to()) subtitleViewers.start(player.getUUID(), send.generation());
            sendSubtitlePacket(SubtitlePacket.reset(pos, send.generation()), send.to());
        } else if (send.kind() == VideoRelayState.Kind.CLOCK) {
            TrackSink sink = currentSink;
            for (ServerPlayer player : send.to()) {
                UUID id = player.getUUID();
                String key = subtitleViewers.key(id);
                SubtitleShares.Share share = sink == null || key == null ? null : sharesFor(sink, id).share(key);
                boolean watching = isWatcher(player);
                long nowNanos = System.nanoTime();
                pictureCues.taken().clear();
                SubtitleViewers.Step step = subtitleViewers.clock(id, send.generation(),
                        share == null ? -1 : share.id(), share == null ? List.of() : share.cues().cues(),
                        send.millis(), send.millis() + SUBTITLE_WINDOW_MILLIS,
                        cue -> pictureCues.take(player, watching, cue,
                                (viewer, bytes, at) -> delivery.send(viewer, bytes, at, false), nowNanos));
                List<ServerPlayer> to = List.of(player);
                if (step.reset()) sendSubtitlePacket(SubtitlePacket.reset(pos, send.generation()), to);
                List<SubtitleCue> due = textOnly(step.due());
                for (int from = 0; from < due.size(); from += SubtitlePacket.MAX_CUES_PER_PACKET) {
                    sendSubtitlePacket(SubtitlePacket.cues(pos, send.generation(),
                            due.subList(from, Math.min(due.size(), from + SubtitlePacket.MAX_CUES_PER_PACKET))), to);
                }
                sendPictureCues(player, send.generation(), nowNanos);
            }
        }
    }

    // Counted where the picture's frames are, for Stats and for the viewer's own backlog.
    private void sendPictureCues(ServerPlayer player, int generation, long nowNanos) {
        for (PictureWire wire : pictureCues.taken()) {
            ServerActivity.SERVER.pictureSent(wire.bytes());
            PlayerConnections.picturesSent(player, this, wire.bytes(), nowNanos);
            try {
                Network.sendToPlayer(player, new SubtitlePicturePacket(pos, generation, wire));
            } catch (RuntimeException e) {
                if (deliveryFailures++ == 0) {
                    LOGGER.error("Subtitle delivery for receiver {} failed; later failures are counted, not "
                            + "logged", pos, e);
                }
            }
        }
        pictureCues.taken().clear();
    }

    // Picture cues go in their own payload, to watchers alone.
    private static List<SubtitleCue> textOnly(List<SubtitleCue> due) {
        List<SubtitleCue> text = new ArrayList<>(due.size());
        for (SubtitleCue cue : due) {
            if (!cue.isPicture()) text.add(cue);
        }
        return text;
    }

    private void sendSubtitlePacket(SubtitlePacket packet, List<ServerPlayer> to) {
        for (ServerPlayer player : to) {
            try {
                Network.sendToPlayer(player, packet);
            } catch (RuntimeException e) {
                if (deliveryFailures++ == 0) {
                    LOGGER.error("Subtitle delivery for receiver {} failed; later failures are counted, not "
                            + "logged", pos, e);
                }
            }
        }
    }

    // The server's cap and each viewer's own connection decide whether a picture goes to that viewer now.
    private final class Delivery implements VideoRelayState.Gate<ServerPlayer> {
        @Override
        public boolean decodes(ServerPlayer viewer) {
            return decodesSent(viewer);
        }

        @Override
        public boolean send(ServerPlayer viewer, int bytes, long nowNanos, boolean kept) {
            if (!decodesSent(viewer)) return false;
            long rate = state.liveBytesPerSecond();
            if (!PlayerConnections.maySend(viewer, VideoRelay.this, rate, nowNanos, kept)) return false;
            return UploadCap.SERVER.trySend(VideoRelay.this, bytes, nowNanos, kept);
        }

        @Override
        public boolean replay(ServerPlayer viewer, long bytes, long nowNanos) {
            ViewerLink<VideoRelay> link = PlayerConnections.link(viewer.getUUID());
            if (link == null || !link.mayReplay(VideoRelay.this, nowNanos)) return false;
            return UploadCap.SERVER.tryReplay(VideoRelay.this, bytes, nowNanos);
        }
    }

    // Each viewer is told when its pictures stop for a slow connection, and again when they come back; a start also
    // repeats it, as the viewer's game may have made its receiver afresh.
    private void tellLinks(List<VideoRelayState.Send<ServerPlayer>> sends) {
        Set<ServerPlayer> started = new HashSet<>();
        for (VideoRelayState.Send<ServerPlayer> send : sends) {
            if (send.kind() == VideoRelayState.Kind.START) started.addAll(send.to());
        }
        boolean serverBehind = false;
        List<ServerPlayer> watching;
        synchronized (watcherPlayers) {
            watching = new ArrayList<>(watcherPlayers.values());
        }
        for (ServerPlayer player : watching) {
            VideoNoticeS2CPacket.Notice notice = VideoNoticeS2CPacket.Notice.NONE;
            if (!decodesSent(player)) {
                notice = VideoNoticeS2CPacket.Notice.NOT_DECODED;
            } else if (PlayerConnections.held(player.getUUID(), this)) {
                if (!serverBehind) serverBehind = serverBehind();
                notice = serverBehind ? VideoNoticeS2CPacket.Notice.SERVER_NETWORK
                        : VideoNoticeS2CPacket.Notice.VIEWER_NETWORK;
            }
            VideoNoticeS2CPacket.Notice before = noticesTold.getOrDefault(player.getUUID(),
                    VideoNoticeS2CPacket.Notice.NONE);
            if (notice == before && !(started.contains(player) && notice != VideoNoticeS2CPacket.Notice.NONE)) {
                continue;
            }
            noticesTold.put(player.getUUID(), notice);
            // forgetPlayer runs once the player is marked gone, so this put is undone if it came after it.
            if (player.hasDisconnected()) {
                noticesTold.remove(player.getUUID());
                continue;
            }
            if (notice != before) logLink(player, notice);
            try {
                Network.sendToPlayer(player, new VideoNoticeS2CPacket(pos, notice));
            } catch (RuntimeException e) {
                if (deliveryFailures++ == 0) {
                    LOGGER.error("Video notice delivery for receiver {} failed; later failures are counted, not logged",
                            pos, e);
                }
            }
        }
    }

    private void logLink(ServerPlayer player, VideoNoticeS2CPacket.Notice notice) {
        String name = player.getScoreboardName();
        String at = pos.toShortString();
        switch (notice) {
            case NONE -> LOGGER.info("{} is sent receiver {}'s pictures again.", name, at);
            case VIEWER_NETWORK -> LOGGER.info("{}'s connection can't keep up with receiver {}'s pictures; "
                    + "they stop for that player and are tried again later.", name, at);
            case NOT_DECODED -> LOGGER.debug("{}'s game reported it can't decode receiver {}'s picture; "
                    + "it is sent none.", name, at);
            case SERVER_NETWORK -> LOGGER.info("The server's connection can't keep up with the pictures it "
                    + "sends; {} stops getting receiver {}'s for now.", name, at);
        }
    }

    // Every player being sent pictures anywhere on the server is behind: it is the server's connection, not theirs.
    private static boolean serverBehind() {
        List<List<UUID>> watched = new ArrayList<>();
        for (VideoRelay relay : LIVE) watched.add(relay.watcherIds());
        return ViewerLink.serverBehind(watched, PlayerConnections::link);
    }

    public static List<VideoRelay> live() {
        return List.copyOf(LIVE);
    }

    public BlockPos position() {
        return pos;
    }

    public List<UUID> watcherIds() {
        synchronized (watcherPlayers) {
            return List.copyOf(watcherPlayers.keySet());
        }
    }

    public long heldBytes() {
        return state.queuedBytes();
    }

    public long surroundBytes() {
        return surround.heldBytes();
    }

    public ServerLevel level() {
        return level;
    }

    public boolean passing() {
        return passing;
    }

    // What the last run of this receiver's picture was decided to be: sent as it is or copied, and why.
    public @Nullable Passthrough.Decision lastDecision() {
        synchronized (placeLock) {
            return lastDecision;
        }
    }

    public record Viewer(ServerPlayer player, VideoCapabilities capabilities) {}

    // The players this relay sends pictures to, the one record the log's viewer counts and the status both read.
    public List<Viewer> watchers() {
        List<ServerPlayer> players;
        synchronized (watcherPlayers) {
            players = new ArrayList<>(watcherPlayers.values());
        }
        List<Viewer> viewers = new ArrayList<>();
        for (ServerPlayer player : players) {
            if (player.hasDisconnected()) continue;
            viewers.add(new Viewer(player, ViewerCapabilities.of(player)));
        }
        return viewers;
    }

    private void noticeScreens() {
        boolean has = !screens.isEmpty();
        hadScreens = has;
        if (screens.equals(targetScreens)) return;
        targetScreens = List.copyOf(screens);
        // A screen linked part-way changes what the picture is planned for, as a new track or a seek would.
        TrackSink sink = currentSink;
        if (sink != null && sink.track instanceof VideoCapableTrack video) video.setPictureTarget(pictureTarget());
    }

    private void copyWhenTooLarge() {
        long large = state.tooLargeUnits();
        if (large <= tooLargeSeen) return;
        tooLargeSeen = large;
        TrackSink sink = currentSink;
        if (sink == null || !passing) return;
        String identifier = sink.identifier();
        if (identifier.equals(forcedCopyFor)) return;
        forcedCopyFor = identifier;
        LOGGER.info("Receiver at {} makes a copy: {}.", pos.toShortString(), FORCED_COPY_REASON);
    }

    private void reportTooLarge() {
        copyWhenTooLarge();
        if (tooLargeReported || state.tooLargeUnits() == 0) return;
        tooLargeReported = true;
        LOGGER.warn("A picture of {} bytes for receiver {} is more than one video packet carries ({}); "
                        + "it was dropped, and its screens wait for the next keyframe. Any more are counted, "
                        + "not logged.",
                state.firstTooLargeBytes(), pos.toShortString(), VideoPacket.MAX_DATA);
    }

    public boolean pictureExpected() {
        TrackSink sink = currentSink;
        if (sink == null || sink.gaveUp || sink.parked || !sink.hasScreens() || !sink.wantsPicture()) return false;
        AudioTrack track = sink.track;
        return track != null && !track.getInfo().isStream;
    }

    public boolean keyframeNear(long trackMillis) {
        long at = keyframeMillis;
        return at != Long.MIN_VALUE && at <= trackMillis + KEYFRAME_AFTER_MILLIS;
    }

    // The new run's first keyframe has come, near the target or not.
    public boolean keyframeKnown() {
        return keyframeMillis != Long.MIN_VALUE;
    }

    public long keyframeMillis() {
        return keyframeMillis;
    }

    static final long KEYFRAME_AFTER_MILLIS = 3_000;

    private final class TrackSink implements VideoSink {
        private final AudioTrack track;
        private final String trackKey;
        private volatile SubtitleSource subtitleSource;
        // One for the track's whole play, so a new source keeps the readers it shares and the minute's starts.
        private final SubtitleShares shares = new SubtitleShares(this::extract, SubtitlePool.EXECUTOR,
                SubtitlePool.BUDGET);
        private volatile boolean gaveUp;
        private volatile boolean parked;
        private final ParameterSets parameterSets = new ParameterSets();
        private final SlowRetry retry;

        TrackSink(AudioTrack track, SlowRetry retry) {
            this.track = track;
            this.trackKey = SubtitleRecall.trackKey(track.getIdentifier());
            this.retry = retry;
        }

        @Override
        public Passthrough.Decision passthrough(MediaProbe probe, boolean outsideTs) {
            Passthrough.Budget budget = budget();
            Passthrough.Decision decision = Passthrough.decide(probe, viewerCapabilities(), outsideTs, budget);
            if (decision.pass() && passing && budget.capped()
                    && UploadCap.SERVER.refusedLately(VideoRelay.this, System.nanoTime())) {
                decision = Passthrough.overTheCap(decision, budget);
            }
            if (identifier().equals(forcedCopyFor) && !decision.forBandwidth()) {
                decision = Passthrough.Decision.copy(Passthrough.Why.PACKET, FORCED_COPY_REASON, decision.picture())
                        .withFallback(decision.passed());
            }
            String text = decision.pass() ? "passes its picture through: " + decision.detail()
                    : "makes a copy: " + decision.detail();
            synchronized (placeLock) {
                lastDecision = decision;
                // Told when it turns between passing and copying; the viewer counts that move with every look are not.
                if (!text.equals(lastPassText)) {
                    boolean turned = lastPassText == null || lastPassPasses != decision.pass();
                    lastPassText = text;
                    lastPassPasses = decision.pass();
                    if (turned) LOGGER.info("Receiver at {} {}.", pos.toShortString(), text);
                    else LOGGER.debug("Receiver at {} {}.", pos.toShortString(), text);
                }
            }
            return decision;
        }

        @Override
        public long bandwidthKbps() {
            return budget().bitsPerViewer() / 1000;
        }

        @Override
        public Set<VideoCodec> watchersShow(int width, int height) {
            Set<VideoCodec> shown = EnumSet.allOf(VideoCodec.class);
            for (VideoCapabilities viewer : viewerCapabilities()) {
                if (!viewer.counts()) continue;
                shown.removeIf(codec -> !viewer.decodes(codec, width, height, false));
            }
            return shown;
        }

        @Override
        public void parked(boolean parked) {
            this.parked = parked;
        }

        @Override
        public void copying(VideoStream stream, int width, int height) {
            passing = false;
            named = true;
            startStream = stream;
            startWidth = width;
            startHeight = height;
        }

        @Override
        public boolean watchersShow(VideoStream stream, int width, int height) {
            for (VideoCapabilities viewer : viewerCapabilities()) {
                if (viewer.counts() && !viewer.decodes(stream, width, height)) return false;
            }
            return true;
        }

        @Override
        public boolean watchersPlaySmoothly(VideoCodec codec, int width, int height, double fps) {
            for (VideoCapabilities viewer : viewerCapabilities()) {
                if (viewer.counts() && !viewer.playsSmoothly(codec, width, height, fps)) return false;
            }
            return true;
        }

        @Override
        public boolean paused() {
            return playerPaused.getAsBoolean();
        }

        @Override
        public long panelKey() {
            return pos.asLong();
        }

        @Override
        public Object panelOwner() {
            return VideoRelay.this;
        }

        @Override
        public String panelTitle() {
            return track.getInfo().title == null ? "" : track.getInfo().title;
        }

        @Override
        public void passingThrough(@Nullable VideoStream stream, int width, int height) {
            passing = stream != null;
            named = stream != null;
            startStream = stream == null ? VideoStream.H264 : stream;
            startWidth = stream == null ? 0 : width;
            startHeight = stream == null ? 0 : height;
        }

        @Override
        public void begin(int generation, long startMillis) {
            gaveUp = false;
            pictureComing(this);
            keyframeMillis = Long.MIN_VALUE;
            parameterSets.clear();
            state.begin(track, generation, startMillis);
        }

        @Override
        public void accept(int generation, long ptsMillis, VideoAccessUnit unit) {
            VideoRelayState.Accepted taken = state.accept(track, generation, ptsMillis, unit.keyframe(),
                    parameterSets.complete(unit.annexB(), unit.codec(), unit.keyframe()));
            // A run voided by a seek may still deliver a keyframe; only the new run's may end a seek's hold.
            if (unit.keyframe() && taken == VideoRelayState.Accepted.QUEUED && keyframeMillis == Long.MIN_VALUE) {
                keyframeMillis = ptsMillis;
            }
        }

        @Override
        public void end(int generation) {
            state.end(track, generation);
        }

        @Override
        public void abandon() {
            abandon(NoPictureReason.NONE);
        }

        @Override
        public void abandon(NoPictureReason reason) {
            gaveUp = true;
            state.abandon(track);
            releasePicturePlace();
            noPictureComing(this, reason);
        }

        @Override
        public PictureAdmission.Answer askPicturePlace(PicturePressure.Wish wish) {
            PictureCopies.tickEverySecond();
            PicturePressure.Wish asked = wish.known() ? wish : wishForDisplays();
            synchronized (placeLock) {
                if (placesClosed || currentSink != this) {
                    return new PictureAdmission.Answer(PictureAdmission.Kind.GONE, null);
                }
                if (carriedTo == this) carriedTo = null;
                int ceiling = SoundstageConfig.get().maxPicturesEncoding();
                int before = PLACES.taken();
                long now = System.nanoTime();
                PictureAdmission.Answer answer = PLACES.take(VideoRelay.this, ceiling, admission, now, asked, ROOM);
                if (answer.admitted() && PLACES.taken() > before) placeTakenNanos = now;
                tell(answer, before);
                return answer;
            }
        }

        @Override
        public long pictureAdmittedNanos() {
            synchronized (placeLock) {
                return placeTakenNanos;
            }
        }

        private PicturePressure.Wish wishForDisplays() {
            int cap = SoundstageConfig.get().maxVideoHeight();
            long pixels = (long) PictureSize.sixteenByNineWidth(cap) * cap;
            return new PicturePressure.Wish(Math.round(pixels * PicturePressure.FRAME_RATE), cap,
                    PicturePressure.FRAME_RATE);
        }

        // A picture's first wait is told; a wait that only changes its reason, as the load moves, is logged quietly.
        private void tell(PictureAdmission.Answer answer, int before) {
            PictureAdmission.Kind kind = answer.kind();
            if (kind == lastAnswer) return;
            boolean told = kind == PictureAdmission.Kind.ADMITTED || lastAnswer == null
                    || lastAnswer == PictureAdmission.Kind.ADMITTED;
            lastAnswer = kind;
            String measure = answer.reading() == null ? "" : "; " + answer.reading().describe();
            String line = switch (kind) {
                case ADMITTED -> PLACES.taken() <= before ? null : "may encode its picture"
                        + (answer.height() > 0 ? " at no more than " + answer.height() + " lines" : "") + ", "
                        + PLACES.taken() + " of them now" + measure;
                case CEILING -> "waits to encode its picture: " + before + " are encoding, as many as "
                        + "maxPicturesEncoding allows";
                case SETTLING -> "waits to encode its picture: another one started under "
                        + PictureAdmission.SETTLE_NANOS / 1_000_000_000L + " s ago";
                case COPY_BEHIND -> "waits to encode its picture: a picture being made is not yet well ahead of "
                        + "playback";
                case CATCHING_UP -> "waits to encode its picture: the processors are busy while the server's copies "
                        + "catch up with playback" + measure;
                case BUSY -> "waits to encode its picture: the processors are busy" + measure;
                case NO_ROOM -> "waits to encode its picture: the processors have no room for one, even at the "
                        + "smallest size" + measure;
                case RESTING -> "waits to encode its picture: a picture was taken off to make room on the "
                        + "processors under a minute ago";
                case GONE -> null;
            };
            if (line == null) return;
            if (told) LOGGER.info("Receiver {} {}.", pos.toShortString(), line);
            else LOGGER.debug("Receiver {} {}.", pos.toShortString(), line);
        }

        @Override
        public void releasePicturePlace() {
            synchronized (placeLock) {
                if (currentSink != this) return;
                if (carriedTo == this) carriedTo = null;
                PLACES.release(VideoRelay.this);
            }
        }

        @Override
        public int rememberedStep() {
            return steps.remembered(System.nanoTime());
        }

        @Override
        public void stepped(int height) {
            steps.stepped(height, System.nanoTime());
        }

        @Override
        public SlowRetry pictureRetry() {
            return retry;
        }

        @Override
        public boolean hasScreens() {
            return !screens.isEmpty();
        }

        @Override
        public boolean wantsPicture() {
            return wantsPicture.getAsBoolean();
        }

        @Override
        public boolean unwatched() {
            return state.unwatched(System.nanoTime());
        }

        @Override
        public boolean watched() {
            return state.anyCounted(System.nanoTime());
        }

        @Override
        public SurroundBuffer surround() {
            return surround;
        }

        @Override
        public void subtitleSource(SubtitleSource source) {
            subtitleSource = source;
            shares.sourceChanged(source::lasts);
            subtitlesDirty = true;
        }

        private void extract(String key, CueSink deliver, BooleanSupplier wanted) {
            SubtitleSource source = subtitleSource;
            if (source != null) source.extract(key, deliver, wanted);
        }

        boolean offersSubtitles() {
            SubtitleSource source = subtitleSource;
            return source != null && !source.options().isEmpty();
        }

        String identifier() {
            return track.getIdentifier();
        }

        SubtitleOptionsS2CPacket optionsPacket(BlockPos receiverPos, String choice, @Nullable String autoKey) {
            SubtitleSource source = subtitleSource;
            return new SubtitleOptionsS2CPacket(receiverPos, source.options(), choice, autoKey, trackKey);
        }
    }
}
