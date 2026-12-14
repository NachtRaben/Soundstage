package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.audio.QuietExit;
import com.nachtraben.soundstage.core.video.KeptGroup;
import com.nachtraben.soundstage.core.video.WatchState;
import com.nachtraben.soundstage.core.video.Watching;
import com.nachtraben.soundstage.core.video.DecodePace;
import com.nachtraben.soundstage.core.video.DecodeStall;
import com.nachtraben.soundstage.core.video.DecoderChoices;
import com.nachtraben.soundstage.core.video.H264Headers;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.PictureMemory;
import com.nachtraben.soundstage.core.video.PicturePacing;
import com.nachtraben.soundstage.core.video.PictureWatchers;
import com.nachtraben.soundstage.core.video.ProviderReasons;
import com.nachtraben.soundstage.core.video.QueuedBytes;
import com.nachtraben.soundstage.core.video.TooSlow;
import com.nachtraben.soundstage.core.video.StallLog;
import com.nachtraben.soundstage.core.video.StreamConfigs;
import com.nachtraben.soundstage.core.video.UnitAssembler;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoClock;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoMemoryBudget;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.network.VideoFailureC2SPacket;
import com.nachtraben.soundstage.network.VideoNoticeS2CPacket;
import com.nachtraben.soundstage.network.VideoPacket;
import com.nachtraben.soundstage.network.VideoWatchC2SPacket;
import dev.armadeus.armalib.platform.client.ClientNetwork;
import dev.armadeus.armalib.ui.StageRing;
import dev.armadeus.armaweave.host.VideoFrame;
import dev.armadeus.armaweave.media.Fallback;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.play.FrameMetadata;
import dev.armadeus.armaweave.media.play.PlaybackQuality;
import dev.armadeus.armaweave.media.play.PresenterOptions;
import dev.armadeus.armaweave.media.play.VideoPresenter;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

final class ClientVideoReceiver {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final int POOL_SIZE = 5;

    static final long SKIP_BEHIND_MILLIS = 1000;

    // The pictures a decoder may hold back besides its references, reserved with them.
    private static final int DECODER_PICTURES = 4;
    // References taken for a stream whose units declare none: HEVC, VP9 and AV1 here.
    private static final int SIZED_REFERENCES = 6;

    private static final long ADOPT_AFTER_NANOS = 2_000_000_000L;

    // A clock with no time yet: no picture is due, so the presenter only decodes ahead.
    private static final long NO_CLOCK_NANOS = Long.MIN_VALUE / 4;

    final BlockPos pos;
    private static final AtomicLong TEXTURE_SERIAL = new AtomicLong();
    private final VideoClock clock;

    private final Object lock = new Object();
    private final WatchState watch = new WatchState(System.nanoTime());
    private final DecodePace pace = new DecodePace();
    private final PicturePacing pacing = new PicturePacing(VideoBackends.METRICS);
    private final DecodeStall stall = new DecodeStall();
    private final TooSlow<BlockPos> tooSlow;

    private final UnitAssembler pieces = new UnitAssembler(VideoPacket.MAX_DATA);
    private final QueuedBytes queuedBytes = new QueuedBytes();
    // What arrived from the newest keyframe at or before the clock, so a return from the keep starts there.
    private final KeptGroup kept = new KeptGroup();
    private boolean keeping;
    // The newest unit given to the presenter since it last started; a keyframe before it is the server's replay.
    private long lastFedPts = Long.MIN_VALUE;
    private final VideoMemoryBudget.Share unitMemory = ClientVideoReceivers.MEMORY.share();
    private final PictureMemory memory = new PictureMemory(ClientVideoReceivers.MEMORY, POOL_SIZE);
    private final PresenterStager stager = new PresenterStager(new StageRing.Budget() {
        @Override
        public boolean grow(long bytes) {
            return stageGrew(bytes);
        }

        @Override
        public void shrink(long bytes) {
            synchronized (lock) {
                if (!closed) memory.slotDropped(bytes);
            }
        }
    });
    private final PictureUpload upload;
    private final TextureKeep textureKeep = new TextureKeep();
    // Made at the first keyframe a watched stream sends; closed when its pictures are let go. Written under the lock.
    private volatile VideoPresenter presenter;
    private int presenterRun;
    private VideoPresenter driven;
    private boolean driving;
    private VideoPresenter counted;
    private VideoFrame lastFrame;
    private long presentedSeen;
    private int reopensSeen;
    private boolean reported;
    volatile boolean waitingForMemory;
    private boolean closed;
    private long unitsSinceShown;

    private boolean started;
    private boolean named;
    private long lastUnitNanos;
    private int generation;
    private boolean active;
    private long lastAcceptedNanos;
    private ClientVideoReceivers.Frame shown;
    private long presentedRenderFrame = Long.MIN_VALUE;
    private long wantedRenderFrame = Long.MIN_VALUE;
    private int wantedCellsWide;
    private int wantedCellsHigh;
    private int lastCellsWide;
    private int lastCellsHigh;
    private ClientVideoReceivers.Frame presented;
    private long returnedNanos;
    // A catch-up under way since then: a return from the keep, a replay, or a presenter starting at a keyframe.
    private long catchUpNanos = NO_CATCH_UP;
    // Back from the keep since then: the last picture stays until a current one replaces it.
    private long resumedNanos = NO_CATCH_UP;
    private static final long NO_CATCH_UP = Long.MIN_VALUE;
    private long shownPtsMillis;

    static final long STALE_PICTURE_MILLIS = 3000;
    private static final int BACKLOG_UNITS = 100;
    private long startedNanos;
    private long shownNanos;
    private ClientVideoReceivers.Frame held;
    private int heldInfoGeneration;

    ClientVideoReceiver(BlockPos pos) {
        this.pos = pos.immutable();
        this.tooSlow = new TooSlow<>(ClientVideoReceivers.SLOW_STOPS, this.pos);
        this.upload = new PictureUpload(ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID,
                "video/" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ() + "_" + TEXTURE_SERIAL.incrementAndGet()));
        this.clock = new VideoClock(0);
    }

    private volatile VideoStream stream = VideoStream.H264;
    private volatile int streamWidth;
    private volatile int streamHeight;
    private volatile int failureReportedFor = Integer.MIN_VALUE;

    void start(int generation, long nowNanos, VideoStream stream, int width, int height) {
        this.stream = stream;
        streamWidth = width;
        streamHeight = height;
        named = true;
        start(generation, nowNanos, reserved(sized(width, height), stream.bytesPerSample()));
    }

    // This computer has no decoder for the stream, or the server says the decoders it reported cannot show it.
    boolean needsSetup() {
        boolean notDecoded = networkNotice == VideoNoticeS2CPacket.Notice.NOT_DECODED && started && active;
        return notDecoded || DecoderChoices.setupNeeded(started && active, tooSlow.stopped(), decodesStream);
    }

    // No decoder here reads the stream: the client still says it watches, so the server can convert for it.
    private boolean cannotDecode() {
        return DecoderChoices.setupNeeded(started && active, false, decodesStream);
    }

    private final BooleanSupplier decodesStream = () -> VideoBackends.canDecode(stream);

    private volatile boolean decodeFailed;
    private volatile String decoderName;

    // The media module's id for the decoder that made this receiver's last picture, or null.
    String decoderName() {
        return decoderName;
    }
    private volatile VideoNoticeS2CPacket.Notice networkNotice = VideoNoticeS2CPacket.Notice.NONE;

    // The server stopped this computer's pictures because a connection can't keep up; the card says whose.
    void networkNotice(VideoNoticeS2CPacket.Notice notice) {
        if (notice == networkNotice) return;
        networkNotice = notice;
        if (notice == VideoNoticeS2CPacket.Notice.NONE) return;
        synchronized (lock) {
            closePresenter();
        }
        forgetPicture();
    }

    String notice() {
        String key = noticeKey();
        return key == null ? "" : Component.translatable(key).getString();
    }

    // The card's notice as its language key, or null: this computer's own trouble with the picture, cheap to ask.
    String noticeKey() {
        VideoNoticeS2CPacket.Notice network = networkNotice;
        if (network != VideoNoticeS2CPacket.Notice.NONE && started && active) {
            return switch (network) {
                case VIEWER_NETWORK -> NowPlayingCards.NETWORK_NOTICE;
                case NOT_DECODED -> NowPlayingCards.SETUP_NOTICE;
                default -> NoPictureReason.BANDWIDTH.key();
            };
        }
        if (tooSlow.stopped() && started && active) return NowPlayingCards.TOO_SLOW_NOTICE;
        if (needsSetup()) return NowPlayingCards.SETUP_NOTICE;
        if (!started || !active) return null;
        VideoStream wanted = stream;
        int width = streamWidth, height = streamHeight;
        VideoCapabilities known = VideoBackends.capabilities();
        // The codec and size are the decoders page's to show; the card says what to do.
        if (width > 0 && known != null && !known.decodes(wanted.codec(), width, height, wanted.deep())) {
            return NowPlayingCards.SETUP_NOTICE;
        }
        return decodeFailed ? "gui.soundstage.card.decode_failed" : null;
    }

    // The server only logs the report; with every decoder switched off there is nothing to tell it.
    private void reportFailure(String reason, int at) {
        if (failureReportedFor == at || !VideoBackends.anyOn()) return;
        failureReportedFor = at;
        LOGGER.info("video for receiver {} cannot be decoded here ({}); the server is told",
                pos.toShortString(), reason);
        ClientNetwork.sendToServer(new VideoFailureC2SPacket(pos, at, reason));
    }

    // expected: what the new stream will ask to decode, or NONE where its START is not yet known.
    private void start(int generation, long nowNanos, H264Headers.Needs expected) {
        boolean sameGeneration = started && active && generation == this.generation;
        if (!sameGeneration && tooSlow.newRun(generation, VideoBackends.generation())) {
            LOGGER.info("video for receiver {} is tried again from its new start", pos.toShortString());
        }
        started = true;
        this.generation = generation;
        active = true;
        lastAcceptedNanos = nowNanos;
        startedNanos = nowNanos;
        if (!sameGeneration) decodeFailed = false;
        if (sameGeneration) {
            presented = null;
            presentedRenderFrame = Long.MIN_VALUE;
        } else {
            forgetPicture();
        }
        clock.start(nowNanos);
        synchronized (lock) {
            VideoPresenter p = presenter;
            if (sameGeneration && p != null) {
                p.reset();
                clearUnits();
                unitsSinceShown = 0;
            } else {
                closePresenter();
                reported = false;
                if (named) memory.maxPixels(PictureMemory.NATIVE_MAX_CODED_PIXELS * stream.bytesPerSample());
                memory.newRun(expected);
            }
            pace.newRun();
        }
        if (watch.drawn() && seen(nowNanos) && !held()) tell(Watching.VIEWING);
    }

    void stop(int generation, long nowNanos) {
        if (!started || generation != this.generation) return;
        lastAcceptedNanos = nowNanos;
        if (!active) return;
        active = false;
        forgetPicture();
        synchronized (lock) {
            releasePictures();
        }
        stager.closeReleased();
    }

    // Under the lock, as each unit arrives: held and decoded while viewed and until the tick starts the keep, only held
    // while kept, dropped once released.
    private void arrived(long ptsMillis, boolean keyframe, byte[] data, long nowNanos) {
        WatchState.Phase phase = watch.phase(nowNanos);
        if (phase == WatchState.Phase.RELEASED) return;
        if (KeptGroup.replayStarts(ptsMillis, keyframe, lastFedPts)) restartUnits();
        boolean held = kept.add(ptsMillis, keyframe, false, data);
        if (phase == WatchState.Phase.KEPT && keeping) {
            if (!held || !unitsChanged()) giveUpKeep();
            return;
        }
        if (!unitsChanged()) dropKept();
        feed(ptsMillis, keyframe, data, nowNanos);
    }

    void frame(int generation, long ptsMillis, boolean keyframe, byte[] data, long nowNanos) {
        if (!accepts(generation, nowNanos)) return;
        lastAcceptedNanos = nowNanos;
        lastUnitNanos = nowNanos;
        watch.fed();
        if (data.length == 0 || !named) return;
        synchronized (lock) {
            if (closed || held() || !active) return;
            if (networkNotice != VideoNoticeS2CPacket.Notice.NONE) return;
            arrived(ptsMillis, keyframe, data, nowNanos);
        }
    }

    // Under the lock: one unit to the presenter, opened at a keyframe within the memory admit() reserved.
    private void feed(long ptsMillis, boolean keyframe, byte[] data, long nowNanos) {
        unitsSinceShown++;
        // A new set may come in any unit; one that is no keyframe pays only for the bytes before its first slice.
        if ((keyframe || stream.codec() == VideoCodec.H264 && H264Headers.carriesSps(data)) && !admit(data)) return;
        VideoPresenter p = presenter;
        if (p == null) {
            if (!keyframe) return;
            p = open(data);
            catchUpNanos = nowNanos;
        }
        long queuedNow = queuedBytes.add(data.length, p.queued());
        if (!unitMemory.hold(heldBytes(queuedNow)) && !(ClientVideoReceivers.releaseKept(this) && unitsChanged())) {
            p.reset();
            clearUnits();
            return;
        }
        if (keyframe) pace.keyframe(nowNanos);
        pace.arrived(clock.lineMillisAt(nowNanos));
        p.push(StreamConfigs.chunk(data, ptsMillis, keyframe));
        lastFedPts = Math.max(lastFedPts, ptsMillis);
        int queued = p.queued();
        // A catch-up pushes a whole group at once, which is no backlog.
        if (!catchingUp(nowNanos) && queued >= BACKLOG_UNITS) {
            StallLog.note("client picture backlog", "receiver " + pos.toShortString(),
                    ptsMillis + " ms of the film, " + queued + " pictures waiting to decode",
                    Math.round(ptsMillis - clock.lineMillisAt(nowNanos)));
        }
    }

    // Under the lock, once a tick while kept: nothing decodes, the decoder stays open and the last picture stays.
    private void keep() {
        if (keeping) return;
        keeping = true;
        VideoPresenter p = presenter;
        if (p != null) p.reset();
        queuedBytes.clear();
        lastFedPts = Long.MIN_VALUE;
        unitsChanged();
        stall.progressed();
        unitsSinceShown = 0;
        pace.restart();
    }

    // Under the lock, once a tick: the held units start at the newest keyframe a second behind the server's position,
    // as the server keeps its own, so a next track, a seek, a pause or a stall never empties them by a guessed time.
    private void trimKept(long nowNanos) {
        double serverMillis = clock.serverMillis(nowNanos);
        if (Double.isNaN(serverMillis)) return;
        kept.keepFrom((long) serverMillis, PictureWatchers.KEEP_BEHIND_MILLIS);
        if (unitsChanged()) return;
        if (keeping) giveUpKeep();
        else dropKept();
    }

    // Under the lock: back within the keep, what was held is decoded here, and the server sends on as before. Before
    // the tick started the keep the presenter still has everything, so nothing is pushed again.
    private void resumeKept(long nowNanos) {
        if (!keeping) return;
        keeping = false;
        stall.progressed();
        unitsSinceShown = 0;
        for (KeptGroup.Picture unit : kept.pictures()) {
            feed(unit.ptsMillis(), unit.keyframe(), unit.data(), nowNanos);
        }
    }

    // Under the lock: what the keep held cannot be kept, so everything goes now and the server is told on the tick.
    private void giveUpKeep() {
        watch.giveUp();
        keeping = false;
        releasePictures();
    }

    // Main thread: a watched receiver needs this kept one's memory, so the keep, which is best effort, ends here.
    boolean yieldKeep(long nowNanos) {
        synchronized (lock) {
            if (closed || !keeping && watch.phase(nowNanos) != WatchState.Phase.KEPT) return false;
            giveUpKeep();
        }
        stager.closeReleased();
        return true;
    }

    // Under the lock: the held group goes while viewing goes on, when the budget cannot hold it.
    private void dropKept() {
        kept.clear();
        unitsChanged();
    }

    // Under the lock: what the presenter and the held group have goes, and the stream starts again at this keyframe.
    private void restartUnits() {
        VideoPresenter p = presenter;
        if (p != null) p.reset();
        catchUpNanos = System.nanoTime();
        clearUnits();
        stall.progressed();
        unitsSinceShown = 0;
    }

    void fragment(int generation, long ptsMillis, boolean keyframe, int total, int offset, byte[] piece,
                  long nowNanos) {
        if (!accepts(generation, nowNanos)) return;
        lastAcceptedNanos = nowNanos;
        if (!named) return;
        UnitAssembler.Unit whole;
        synchronized (lock) {
            if (closed || held()) return;
            long heldNow = heldBytes(queuedBytes.held(queued()));
            whole = pieces.accept(generation, ptsMillis, keyframe, total, offset, piece,
                    wanted -> unitMemory.hold(heldNow + wanted));
            unitsChanged();
        }
        if (whole != null) frame(generation, whole.ptsMillis(), whole.keyframe(), whole.data(), nowNanos);
    }

    void heartbeat(int generation, long trackMillis, boolean paused, long nowNanos) {
        if (!accepts(generation, nowNanos)) return;
        lastAcceptedNanos = nowNanos;
        clock.heartbeat(trackMillis, paused, nowNanos);
    }

    long quietNanos(long nowNanos) {
        return nowNanos - lastAcceptedNanos;
    }

    private boolean accepts(int generation, long nowNanos) {
        if (started && generation == this.generation) return active;
        if (!started || nowNanos - lastAcceptedNanos > ADOPT_AFTER_NANOS) {
            // Its stream's codec and size come only with a START, so nothing is decoded until one names them.
            named = false;
            start(generation, nowNanos, H264Headers.Needs.NONE);
            return true;
        }
        return false;
    }

    private void forgetPicture() {
        if (shown != null) held = shown;
        shown = null;
        shownPtsMillis = 0;
        presented = null;
        presentedRenderFrame = Long.MIN_VALUE;
    }

    void want(long renderFrame, int cellsWide, int cellsHigh) {
        if (renderFrame != wantedRenderFrame) {
            lastCellsWide = wantedCellsWide;
            lastCellsHigh = wantedCellsHigh;
            wantedCellsWide = 0;
            wantedCellsHigh = 0;
            wantedRenderFrame = renderFrame;
        }
        wantedCellsWide = Math.max(wantedCellsWide, cellsWide);
        wantedCellsHigh = Math.max(wantedCellsHigh, cellsHigh);
    }

    // A display watching the receiver keeps it viewed; one drawn without watching shows the picture only while
    // another decodes it.
    ClientVideoReceivers.Frame present(long renderFrame, boolean viewed) {
        long now = System.nanoTime();
        if (renderFrame == presentedRenderFrame) {
            if (viewed) watch.glimpsed(now);
            return presented;
        }
        if (!viewed) {
            if (!seen(now)) return null;
            presentedRenderFrame = renderFrame;
            presented = presentNow();
            return presented;
        }
        boolean wasKept = watch.phase(now) == WatchState.Phase.KEPT;
        boolean returning = watch.drawnBy(now);
        if (returning && wasKept) {
            catchUpNanos = now;
            resumedNanos = now;
            synchronized (lock) {
                if (!closed) resumeKept(now);
            }
        } else if (returning) {
            forgetPicture();
            returnedNanos = now;
        }
        presentedRenderFrame = renderFrame;
        if (returning && active && !held()) watchAgain();
        presented = presentNow();
        return presented;
    }

    boolean running() {
        return active;
    }

    boolean waitingForMemory() {
        return waitingForMemory;
    }

    long pictureActivityNanos() {
        return Math.max(startedNanos, Math.max(shownNanos, returnedNanos));
    }

    ClientVideoReceivers.Frame held(int infoGeneration) {
        if (!upload.ready() || held == null || heldInfoGeneration != infoGeneration) return null;
        return held;
    }

    void tick(long nowNanos) {
        if (textureKeep.due(watch.phase(nowNanos), nowNanos) && upload.ready()) releaseTextures();
        if (tooSlow.stopped()) resumeIfDue(nowNanos);
        boolean held = held();
        boolean cannotDecode = cannotDecode();
        // Nothing comes for a stream this computer cannot decode, so its silence is not a dropped watch.
        boolean silenceExplained = networkNotice != VideoNoticeS2CPacket.Notice.NONE || cannotDecode;
        Watching say = watch.tick(nowNanos, active, clock.lineRuns(), silenceExplained, lastUnitNanos, held);
        if (say == Watching.VIEWING) watchAgain();
        else if (say != null) tell(say);
        tickLocked(nowNanos, held, cannotDecode);
        stager.closeReleased();
    }

    private void tickLocked(long nowNanos, boolean held, boolean cannotDecode) {
        synchronized (lock) {
            if (closed) return;
            VideoPresenter p = presenter;
            // A picture held back here is let go as one nobody watches.
            switch (held ? WatchState.Phase.RELEASED : watch.phase(nowNanos)) {
                case VIEWED -> {
                    trimKept(nowNanos);
                    if (p != null && cannotDecode) releasePictures();
                    else if (p != null) watch(p, nowNanos);
                }
                case KEPT -> {
                    keep();
                    trimKept(nowNanos);
                }
                case RELEASED -> {
                    if (p != null || keeping || kept.bytes() > 0) releasePictures();
                }
            }
        }
    }

    // Under the lock, once a tick: the stall and warm-up rules, the too-slow rule and the decoders page's figures.
    private void watch(VideoPresenter p, long nowNanos) {
        double clockMillis = clock.lineMillisAt(nowNanos);
        if (stall.stalled(nowNanos, clockMillis, active && !waitingForMemory && unitsSinceShown > 0)) {
            LOGGER.info("video for receiver {} showed nothing for {} s while pictures arrived ({}); its "
                            + "decoder is rebuilt from the next keyframe", pos.toShortString(),
                    DecodeStall.STALL_NANOS / 1_000_000_000L, stallReason(p, clockMillis));
            closePresenter();
            memory.newRun(H264Headers.Needs.NONE);
            return;
        }
        if (pace.warmFailed(nowNanos)) {
            failDecoding("a keyframe did not decode", true);
            return;
        }
        if (p != counted) {
            counted = p;
            presentedSeen = 0;
            reopensSeen = 0;
            pacing.reset();
            pacing.newCounts();
        }
        PlaybackQuality quality = p.playbackQuality();
        FrameMetadata last = p.lastFrame();
        pacing.passedOver(last == null ? 0 : last.passedOverTotal(), nowNanos);
        noteDecoder(p);
        if (pace.tooSlow(nowNanos, quality.totalVideoFrames())) {
            stopTooSlow();
            LOGGER.info("video for receiver {} stopped on this computer: {} of its pictures were ready in "
                            + "time; it tries again in {} s", pos.toShortString(),
                    String.format(Locale.ROOT, "%.0f%%", pace.lastShare() * 100),
                    tooSlow.waitNanos() / 1_000_000_000L);
            releasePictures();
            return;
        }
        if (last != null && last.presentedFrames() != presentedSeen) {
            presentedSeen = last.presentedFrames();
            VideoBackends.METRICS.decoded(last.processingNanos());
            if (last.readyAheadNanos() != FrameMetadata.READY_AHEAD_UNKNOWN) {
                VideoBackends.METRICS.ready(last.readyAheadNanos() / 1e6);
            }
        }
    }

    // Under the lock, once a tick: the decoder now open after any fallback, its reopens and the providers passed over.
    private void noteDecoder(VideoPresenter p) {
        String provider = p.provider();
        if (provider != null && !provider.equals(decoderName)) {
            decoderName = provider;
            VideoBackends.METRICS.provider(provider);
        }
        int reopens = p.decoderReopens();
        if (reopens > reopensSeen) VideoBackends.METRICS.reopened(reopens - reopensSeen);
        reopensSeen = reopens;
        VideoBackends.METRICS.skipped(ProviderReasons.latest(p.providerAttempts()));
    }

    private void stopTooSlow() {
        VideoBackends.METRICS.stopped();
        tooSlow.stop(System.nanoTime(), generation, VideoBackends.generation());
    }

    private void resumeIfDue(long nowNanos) {
        TooSlow.Resume why;
        synchronized (lock) {
            why = tooSlow.resume(nowNanos, VideoBackends.generation(), pace);
            if (why == TooSlow.Resume.NONE) return;
            closePresenter();
        }
        if (why == TooSlow.Resume.CHOICE) {
            LOGGER.info("video for receiver {} is tried again with the decoder now chosen",
                    pos.toShortString());
        } else {
            LOGGER.info("video for receiver {} tries again to keep up", pos.toShortString());
        }
        forgetPicture();
    }

    // This computer holds the picture back: no video memory for it yet, or a stop of its own. The server is told it is
    // not watching, so it sends nothing meanwhile and starts the picture again from a keyframe once it is.
    private boolean held() {
        return waitingForMemory || stoppedHere();
    }

    private boolean stoppedHere() {
        return tooSlow.stopped() || GpuCompose.broken();
    }

    // Main thread, in the order receivers were refused memory: true once this one leaves the line, with the room it
    // was refused now reserved. One out of view keeps its place and holds nothing.
    boolean wake(long nowNanos) {
        synchronized (lock) {
            if (closed) return true;
            if (!active || stoppedHere() || !seen(nowNanos) || !retry()) return false;
            waitingForMemory = false;
        }
        LOGGER.info("video for receiver {} has the memory to decode again", pos.toShortString());
        return true;
    }

    private boolean tell(Watching state) {
        lastTellStale = watch.said(state, System.nanoTime());
        return ClientNetwork.sendToServer(new VideoWatchC2SPacket(pos, state));
    }

    private boolean lastTellStale;

    // Watching again: the server starts from its next keyframe, so what the presenter held is stale.
    private void watchAgain() {
        if (tell(Watching.VIEWING) && lastTellStale) {
            synchronized (lock) {
                closePresenter();
            }
        }
    }

    private boolean seen(long nowNanos) {
        return watch.seen(nowNanos);
    }

    private ClientVideoReceivers.Frame presentNow() {
        stager.service();
        boolean network = networkNotice != VideoNoticeS2CPacket.Notice.NONE;
        boolean stopped = tooSlow.stopped();
        if (!active || waitingForMemory || stopped || network) {
            if (waitingForMemory || stopped || network) shown = null;
            return null;
        }
        long now = System.nanoTime();
        clock.paused(Minecraft.getInstance().isPaused(), now);
        double heard = heardMillis();
        clock.heard(heard, now);
        double clockMillis = clock.millisAt(now);
        clock.publish(now, clockMillis);
        if (!Double.isNaN(heard) && Math.abs(clockMillis - heard) >= StallLog.MIN_MILLIS) {
            StallLog.note("client picture clock off the sound", "receiver " + pos.toShortString(),
                    Math.round(heard) + " ms of the film", Math.round(clockMillis - heard));
        }
        pacing.frame(now, clockMillis);
        VideoPresenter p = presenter;
        boolean runs = clock.lineRuns();
        if (p != driven) lastFrame = null;
        if (p != null && (p != driven || runs != driving)) p.playing(runs);
        driven = p;
        driving = runs;
        VideoFrame frame = p == null ? null : p.frameAt(now);
        // Back from the keep the last picture stays, stale or not, until a current one replaces it.
        boolean resuming = within(resumedNanos, now);
        if (frame == null || frame == lastFrame) {
            if (shown != null && !catchingUp(now) && clockMillis - shownPtsMillis >= StallLog.MIN_MILLIS) {
                StallLog.note("client picture queue", "receiver " + pos.toShortString(),
                        Math.round(clockMillis) + " ms of the film, " + (p == null ? 0 : p.queued())
                                + " pictures waiting", Math.round(clockMillis - shownPtsMillis));
            }
            if (shown != null && !resuming && clockMillis - shownPtsMillis > STALE_PICTURE_MILLIS) return null;
            return shown;
        }
        lastFrame = frame;
        long ptsMillis = frame.ptsNanos() / 1_000_000L;
        // The held group's keyframe comes out first even when long behind the clock; it would only replace one stale
        // picture with an older one.
        if (resuming && clockMillis - ptsMillis > STALE_PICTURE_MILLIS) return shown;
        resumedNanos = NO_CATCH_UP;
        if (clockMillis - ptsMillis < StallLog.MIN_MILLIS) catchUpNanos = NO_CATCH_UP;
        pacing.shown(now, ptsMillis, clockMillis);
        upload(frame, ptsMillis);
        return shown;
    }

    private boolean catchingUp(long nowNanos) {
        return within(catchUpNanos, nowNanos);
    }

    private static boolean within(long sinceNanos, long nowNanos) {
        return sinceNanos != NO_CATCH_UP && nowNanos - sinceNanos < STALE_PICTURE_MILLIS * 1_000_000L;
    }

    private double heardMillis() {
        ClientAudioReceiver audio = AudioDecoder.getReceiver(pos);
        if (audio == null) return Double.NaN;
        double audible = audio.audibleSequenceThisFrame();
        if (audible < 0) return Double.NaN;
        return audio.timeline().trackMillisAt(audible);
    }

    private void upload(VideoFrame frame, long ptsMillis) {
        long from = System.nanoTime();
        if (!upload.upload(stager.current(), frame, stream, Math.max(wantedCellsWide, lastCellsWide),
                Math.max(wantedCellsHigh, lastCellsHigh))) {
            return;
        }
        VideoBackends.METRICS.handed(System.nanoTime() - from);
        shownPtsMillis = ptsMillis;
        shown = new ClientVideoReceivers.Frame(upload.textureId(), frame.width(), frame.height(), ptsMillis);
        held = shown;
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(pos);
        heldInfoGeneration = info == null ? Integer.MIN_VALUE : info.generation();
        shownNanos = System.nanoTime();
        returnedNanos = 0;
    }

    void close() {
        synchronized (lock) {
            closed = true;
            closePresenter();
            stager.close();
            unitMemory.release();
            memory.close();
        }
        stager.closeReleased();
        active = false;
        releaseTextures();
    }

    // Main thread: the last picture goes with its textures; the next picture shown makes them again.
    private void releaseTextures() {
        forgetPicture();
        held = null;
        upload.release();
    }

    private long clockNanos() {
        double millis = clock.lineMillisAt(System.nanoTime());
        return Double.isNaN(millis) ? NO_CLOCK_NANOS : (long) (millis * 1_000_000.0);
    }

    // Under the lock: a presenter for the stream starting at this keyframe, within the memory admit() reserved.
    private VideoPresenter open(byte[] keyframe) {
        VideoStream wanted = stream;
        VideoDecoderConfig config = StreamConfigs.config(wanted, keyframe, streamWidth, streamHeight);
        long pictureBytes = Math.max(1, memory.limit().pixels()) * 3 / 2;
        PresenterOptions options = PresenterOptions.builder()
                .maxLatenessMillis(DecodePace.SHOW_LATE_MILLIS)
                .skipBehindMillis(SKIP_BEHIND_MILLIS)
                .fallback(Fallback.NEXT_KEYFRAME)
                .maxPictures(POOL_SIZE)
                .maxPictureBytes(pictureBytes * POOL_SIZE)
                .build();
        int run = ++presenterRun;
        int track = generation;
        VideoPresenter p = VideoBackends.open(config, this::clockNanos, new VideoPresenter.Events() {
            @Override
            public void picture(int width, int height) {
                pictureDecoded(run, width, height);
            }

            @Override
            public void failed(int code, String message) {
                decoderFailed(run, track, code, message);
            }
        }, options);
        p.stager(stager.forPresenter((ptsNanos, waitedNanos) -> pictureReady(run, p, ptsNanos, waitedNanos)));
        presenter = p;
        return p;
    }

    // The presenter's thread, as each picture is kept.
    private void pictureDecoded(int run, int width, int height) {
        synchronized (lock) {
            if (closed || run != presenterRun) return;
            decodeFailed = false;
            unitsSinceShown = 0;
            stall.progressed();
            pace.picture(System.nanoTime());
        }
    }

    // The presenter's thread, as each picture leaves staging, due or not: when it was ready, less any wait for the
    // render thread, which is the game's pace and not the decoder's.
    private void pictureReady(int run, VideoPresenter p, long ptsNanos, long waitedNanos) {
        double at = clock.lineMillisAt(System.nanoTime() - waitedNanos);
        synchronized (lock) {
            if (closed || run != presenterRun) return;
            pace.ready(at, ptsNanos / 1e6, p.queued());
        }
    }

    // The presenter's thread: its decoder died or none opened; the next keyframe opens another.
    private void decoderFailed(int run, int track, int code, String message) {
        String failure = code == 4 ? "no decoder opens it: " + message : "its decoder stopped: " + message;
        QuietExit.unlessClosing(() -> {
            boolean first;
            synchronized (lock) {
                if (closed || run != presenterRun) return;
                first = markFailed();
            }
            reportFailure(failure, track);
            if (first) logFailure(failure);
        });
    }

    // The pictures and their memory go until the next keyframe; only the first failure in a stream is logged.
    private void failDecoding(String failure, boolean report) {
        if (report) reportFailure(failure, generation);
        boolean first;
        synchronized (lock) {
            first = markFailed();
        }
        if (first) logFailure(failure);
    }

    // Under the lock: true for the stream's first failure.
    private boolean markFailed() {
        decodeFailed = true;
        releasePictures();
        if (reported) return false;
        reported = true;
        return true;
    }

    private void logFailure(String failure) {
        LOGGER.warn("video for receiver {} is not being shown: {}. Later failures in this stream are not "
                + "logged.", pos.toShortString(), failure);
    }

    // Under the lock: the memory a keyframe's stream declares it needs, reserved before it is decoded.
    private boolean admit(byte[] unit) {
        VideoStream wanted = stream;
        VideoCodec codec = wanted.codec();
        // Nothing opens until a decoder reads it; meanwhile the client tick tells the server it is not watching.
        if (!VideoBackends.canDecode(wanted)) {
            reportFailure(VideoBackends.decodes(codec) ? "no decoder here shows " + wanted.describe()
                    : "no decoder here reads " + codec.label(), generation);
            return false;
        }
        int weight = wanted.bytesPerSample();
        H264Headers.Needs declared = codec == VideoCodec.H264 ? H264Headers.needs(unit)
                : sized(streamWidth, streamHeight);
        long maxPixels = PictureMemory.NATIVE_MAX_CODED_PIXELS;
        if (declared.pixels() > maxPixels) {
            failDecoding("its stream declares a picture larger than " + maxPixels + " pixels", false);
            return false;
        }
        if (declared.references() > H264Headers.MAX_REFERENCES) {
            failDecoding("its stream declares more reference pictures than H.264 allows", false);
            return false;
        }
        memory.maxPixels(maxPixels * weight);
        H264Headers.Needs needs = reserved(declared, weight);
        // Room given back goes first to the displays that waited for it, in the order they were refused.
        ClientVideoReceivers.offerRoom(System.nanoTime());
        if (closed || !reserve(needs)) {
            waitForMemory();
            return false;
        }
        return true;
    }

    private static H264Headers.Needs sized(int width, int height) {
        return new H264Headers.Needs((long) Math.max(1, width) * Math.max(1, height), SIZED_REFERENCES);
    }

    // What a stream's declared pictures reserve: each sample's bytes, and the pictures a decoder holds besides them.
    private static H264Headers.Needs reserved(H264Headers.Needs declared, int bytesPerSample) {
        return new H264Headers.Needs(declared.pixels() * bytesPerSample, declared.references() + DECODER_PICTURES);
    }

    // Under the lock: a receiver being watched takes the memory of kept ones first, as the keep is best effort.
    private boolean retry() {
        return memory.retry() || ClientVideoReceivers.releaseKept(this) && memory.retry();
    }

    private boolean reserve(H264Headers.Needs needs) {
        return memory.reserve(needs) || ClientVideoReceivers.releaseKept(this) && memory.reserve(needs);
    }

    private String stallReason(VideoPresenter p, double clockMillis) {
        return "clock " + (Double.isNaN(clockMillis) ? "none" : Math.round(clockMillis) + " ms") + ", " + p.queued()
                + " units queued, " + Math.round(p.behindMillis()) + " ms behind, " + p.pictures() + " pictures held, "
                + unitsSinceShown + " units since the last picture";
    }

    private int queued() {
        VideoPresenter p = presenter;
        return p == null ? 0 : p.queued();
    }

    // False when the client's budget refuses what is held now.
    private boolean unitsChanged() {
        return closed || unitMemory.hold(heldBytes(queuedBytes.held(queued())));
    }

    private long heldBytes(long queued) {
        return KeptGroup.heldOnce(queued, kept.bytes()) + pieces.pendingBytes();
    }

    private void clearUnits() {
        queuedBytes.clear();
        pieces.clear();
        kept.clear();
        lastFedPts = Long.MIN_VALUE;
        unitsChanged();
    }

    // Under the lock: the presenter, its thread, decoder and pictures go; the next keyframe makes another.
    private void closePresenter() {
        VideoPresenter p = presenter;
        presenter = null;
        presenterRun++;
        if (p != null) p.close();
        clearUnits();
        unitsSinceShown = 0;
        pace.restart();
    }

    private void releasePictures() {
        keeping = false;
        closePresenter();
        stager.release();
        if (!closed) memory.release(0);
    }

    private boolean stageGrew(long bytes) {
        synchronized (lock) {
            return !closed && memory.slotGrew(bytes);
        }
    }

    private void waitForMemory() {
        if (!waitingForMemory && !closed) {
            LOGGER.info("video for receiver {} waits to decode: other pictures hold {} MiB of the {} MiB "
                            + "video may use on this computer", pos.toShortString(),
                    (ClientVideoReceivers.MEMORY.held() - memory.held() - unitMemory.held()) >> 20,
                    ClientVideoReceivers.MEMORY.limit() >> 20);
            ClientVideoReceivers.waitForMemory(this);
        }
        waitingForMemory = true;
        releasePictures();
    }
}
