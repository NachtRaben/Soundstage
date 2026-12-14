package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack.PictureRetake;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.BandwidthRule;
import com.nachtraben.soundstage.core.video.CopyPace;
import com.nachtraben.soundstage.core.video.CopyCodec;
import com.nachtraben.soundstage.core.video.PictureCopy;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.PictureStepMemory;
import com.nachtraben.soundstage.core.video.SlowRetry;
import com.nachtraben.soundstage.core.video.SurroundBuffer;
import com.nachtraben.soundstage.core.video.SurroundTap;
import com.nachtraben.soundstage.core.video.RunListener;
import com.nachtraben.soundstage.core.video.VideoAccessUnit;
import com.nachtraben.soundstage.core.video.VideoStamper;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.backend.CopyPlanner;
import com.nachtraben.soundstage.core.video.backend.PictureState;
import com.nachtraben.soundstage.core.video.backend.Plan;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import com.nachtraben.soundstage.Lifetimes;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.Units;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;

final class CopyRuns {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final long SHORT_END_MARGIN_MILLIS = 2_000;

    // A copy keeps a film's own rate up to this; above it, it is made at the picture pressure's rate.
    static final double MAX_FRAME_RATE = 30.5;

    interface Source {
        CopyRun start(long startMillis, Sizing sizing, boolean surround, boolean picture) throws Exception;

        // Before each run is decided, on the playback thread, where a source may fetch what that decision needs.
        default void prepare() {
        }

        default boolean hasSurroundTrack() {
            return false;
        }

        default boolean pictureOptional() {
            return false;
        }

        default int pictureLines() {
            return 0;
        }

        default Plan.Source planSource() {
            return new Plan.Source(pictureLines(), null, false, VideoStream.Transfer.SDR);
        }

        default Passthrough.Decision passthrough() {
            return null;
        }

        boolean hasVideo();

        default PictureSize.Copy fullSize(PictureSize.Target target, int capHeight) {
            return target.copy(0, 0, capHeight);
        }

        default double frameRate() {
            double stated = statedFrameRate();
            return stated > 0 ? stated : PicturePressure.FRAME_RATE;
        }

        // The picture's rate as the source states it, 0 when it states none.
        default double statedFrameRate() {
            return 0;
        }

        default boolean resizable() {
            return true;
        }

        // Whether an add-on's server, not this one, makes the picture this copy is cut from.
        default boolean fromProvider() {
            return false;
        }

        Next ended(RunEnd end) throws Exception;

        // A run that failed by itself, as when a stream is refused part-way: the track ends with the failure unless
        // the source goes on another way.
        default Next failed(RunEnd end, Exception failure) throws Exception {
            throw failure;
        }
    }

    enum Next {
        END,
        AGAIN,
        CONTINUE
    }

    interface Finder {
        Source find() throws Exception;
    }

    enum Waiting {
        LOOKING,
        GO,
        REFUSED
    }

    private static final LifetimeExecutor<ThreadPoolExecutor> FINDERS = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Picture-Form", CopyRuns::finders);

    private static ThreadPoolExecutor finders(String name) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(64),
                DaemonThreads.factory(name));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    record RunEnd(long startMillis, boolean producedSound, long soundEndMillis) {}

    // How a run ended, with its own failure if it had one.
    private record Ran(RunEnd end, Exception failure) {}

    static final class Sizing {
        private final PictureSize.Target target;
        private final int capHeight;
        private final int versionHeight;
        private PictureSize.Copy chosen;

        Sizing(PictureSize.Target target, int capHeight) {
            this(target, capHeight, Integer.MAX_VALUE);
        }

        // `versionHeight` bounds the version of a source that offers several; `capHeight` bounds a copy.
        Sizing(PictureSize.Target target, int capHeight, int versionHeight) {
            this.target = target;
            this.capHeight = capHeight;
            this.versionHeight = versionHeight;
        }

        int formatHeight() {
            return Math.min(target.formatHeight(capHeight), versionHeight);
        }

        PictureSize.Copy copy(int width, int height) {
            chosen = target.copy(width, height, capHeight);
            return chosen;
        }

        PictureSize.Copy chosen() {
            return chosen;
        }
    }

    enum Step {
        NONE,
        SMALLER,
        LARGER,
        NO_PICTURE,
        HELD_OUT,
        // The copy's encoder or decoder failed: no smaller size helps, and nothing is remembered for the receiver.
        FAILED,
        // The copy's encoder refused before its first picture: the track plans its copy again without that choice.
        REPLAN
    }

    private final String describes;
    private final CopyPlanner planner;

    private volatile VideoSink videoSink;
    private volatile PictureSize.Target target = PictureSize.Target.UNKNOWN;
    private volatile PictureSize.Copy watchedPicture;
    private volatile long madeMillis = -1;
    private volatile long picturesLateSinceNanos = -1;
    private final CopyPace pace = new CopyPace();
    private volatile LocalAudioTrackExecutor executor;
    private final PictureState state;
    private volatile long runStartMillis;
    // Written as a run starts and read by the once-a-second sample on the pictures ticker.
    private volatile long runPicturesBase;
    private volatile CopyRun current;
    private volatile boolean stopped;
    private volatile boolean played;
    private volatile PictureSize.Copy runPicture;
    private volatile int runGeneration;
    private final AtomicReference<PicturePressure.Decision> request = new AtomicReference<>();
    private volatile Plan startingPlan;
    private volatile Plan runPlan;
    private final AtomicLong picturesMade = new AtomicLong();
    // The schedule a picture given up for falling behind tries again on; the sink keeps it across a replay.
    private volatile SlowRetry retry = new SlowRetry();
    private volatile long sampledCpuNanos = -1;
    private volatile long sampledAtNanos;
    private volatile int milliCores;

    private long runStart;
    private int generation;
    private long soundEndMillis = -1;
    private int copiesWithSound;

    CopyRuns(String describes, CopyPlanner planner) {
        this.describes = describes;
        this.planner = planner;
        this.state = new PictureState(describes);
    }

    // The relay takes its sink away when the track ends, which is after the run read its last: then it leaves Stats.
    void setVideoSink(VideoSink sink) {
        videoSink = sink;
        if (sink != null) {
            retry = sink.pictureRetry();
            startAtRememberedStep(sink);
        } else if (played) {
            PictureCopies.unlisted(this);
        }
    }

    private void startAtRememberedStep(VideoSink sink) {
        int step = sink.rememberedStep();
        if (state.lowerStep(step)) {
            LOGGER.info("{} starts at no more than {} lines, the size this receiver's pictures were last "
                    + "made at in the last {} minutes; it is made larger when the server has room.", describes, step,
                    PictureStepMemory.KEEP_NANOS / 60_000_000_000L);
        }
    }

    VideoSink videoSink() {
        return videoSink;
    }

    private volatile Source runningSource;
    private volatile Source known;
    private volatile boolean formUnknown;
    private final AtomicBoolean finding = new AtomicBoolean();
    private volatile boolean runCarriesSurround;
    private volatile VideoStream runStream;

    boolean runPassesThrough() {
        return state.runPasses();
    }

    // Tells the viewers what the pictures this run passes on are, once the source knows their size.
    void tellPassingThrough(int width, int height) {
        VideoSink sink = videoSink;
        VideoStream stream = runStream;
        if (sink != null && stream != null) sink.passingThrough(stream, width, height);
    }

    // True once the viewers have wanted another form of the picture for long enough.
    boolean passthroughChanged() {
        Source source = runningSource;
        if (source == null || stopped) return false;
        return state.changed(new Facing(source), runPicture, System.nanoTime());
    }

    boolean awaitsEncoderCheck() {
        return !stopped && state.waitingForCheck();
    }

    boolean surroundPending() {
        Source source = runningSource;
        return source != null && !stopped && !runCarriesSurround && source.hasSurroundTrack() && surroundWanted();
    }

    boolean picturePending() {
        Source source = runningSource;
        boolean pending = source != null && !stopped && !state.runCarriesPicture() && source.hasVideo()
                && source.pictureOptional() && pictureWanted();
        return pending && state.pending(new Facing(source));
    }

    boolean pictureWanted() {
        VideoSink sink = videoSink;
        if (sink == null || !SoundstageConfig.get().enableVideo() || !sink.wantsPicture()) return false;
        return sink.hasScreens();
    }

    boolean pictureMayCome() {
        VideoSink sink = videoSink;
        return sink != null && SoundstageConfig.get().enableVideo() && sink.wantsPicture();
    }

    boolean surroundWanted() {
        VideoSink sink = videoSink;
        SurroundBuffer surround = sink == null ? null : sink.surround();
        return surround != null && surround.wanted();
    }

    PictureSize.Target pictureTarget() {
        return target;
    }

    void setPictureTarget(PictureSize.Target target) {
        this.target = target == null ? PictureSize.Target.UNKNOWN : target;
    }

    private int capHeight() {
        int cap = SoundstageConfig.get().maxVideoHeight();
        int step = state.stepHeight();
        if (step > 0) cap = Math.min(cap, step);
        int bandwidth = state.bandwidthHeight();
        return bandwidth > 0 ? Math.min(cap, bandwidth) : cap;
    }

    // What each viewer may be sent, in kilobits a second: a player's limit or a share of the server's upload cap.
    private int budgetKbps() {
        VideoSink sink = videoSink;
        long kbps = sink == null ? SoundstageConfig.get().maxPlayerKbps() : sink.bandwidthKbps();
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, kbps));
    }

    // The tallest version of a source that offers several, within what each viewer may be sent.
    private int versionHeight() {
        return BandwidthRule.heightFor(budgetKbps());
    }

    // The most a copy may be: within what each viewer may be sent, wherever it is made.
    private int copyCap() {
        return BandwidthRule.versionHeight(capHeight(), budgetKbps());
    }

    int formatHeight() {
        return new Sizing(target, capHeight(), versionHeight()).formatHeight();
    }

    boolean takePlace() {
        Source source = runningSource;
        return takePlace(source != null ? source : known);
    }

    // Asked with what the picture is, so a picture that will be sent as it is takes no place.
    boolean takePlace(Source source) {
        VideoSink sink = videoSink;
        if (sink == null) return true;
        if (source != null) known = source;
        if (source != null && passesThrough(source)) return true;
        PictureAdmission.Answer answer = sink.askPicturePlace(wish(source));
        state.answered(answer.kind());
        if (!answer.admitted()) return false;
        if (state.lowerStep(answer.height())) sink.stepped(answer.height());
        return true;
    }

    void know(Source source) {
        if (source != null) known = source;
    }

    // A track on its library's own path waits for a screen linked part-way, then for a place on the server.
    void awaitScreen() {
        state.awaitScreen();
    }

    void awaitPlace() {
        state.awaitPlace();
    }

    // A copy's once-a-second question: a step, a picture now wanted, a place or pass changed or its encoder switched
    // off starts it again.
    PictureRetake copyRetake(boolean seekable) {
        Step step = seekable ? judgePace() : Step.NONE;
        if (step == Step.NO_PICTURE || step == Step.FAILED) givePictureUp();
        boolean again = step != Step.NONE || picturePending() || placeFreed() || retryTaken()
                || passthroughChanged() || encoderSwitchedOff();
        if (!again) return PictureRetake.NONE;
        return seekable ? PictureRetake.SEEK : PictureRetake.REPLAY;
    }

    // A track on its library's own path until it has a picture: a resize, a changed pass or an encoder switched off
    // starts it again, a picture given up goes back to that path, and a screen or place waited for starts one.
    PictureRetake ownPathRetake(Step step, boolean seekable, Finder form) {
        if (step == Step.SMALLER || step == Step.LARGER || step == Step.REPLAN) return PictureRetake.SEEK;
        if (passthroughChanged()) return seekable ? PictureRetake.SEEK : PictureRetake.REPLAY;
        if (step == Step.NO_PICTURE || step == Step.HELD_OUT || step == Step.FAILED) {
            giveCopyUp();
            return PictureRetake.NONE;
        }
        if (encoderSwitchedOff()) return seekable ? PictureRetake.SEEK : PictureRetake.REPLAY;
        VideoSink sink = videoSink;
        boolean showing = sink != null && sink.hasScreens() && sink.wantsPicture();
        PictureState.OwnPath path = state.ownPath();
        if (path == PictureState.OwnPath.AWAITING_SCREEN && showing) {
            Waiting waiting = pictureMayStart(form);
            if (waiting == Waiting.LOOKING) return PictureRetake.NONE;
            if (waiting == Waiting.GO) return PictureRetake.REPLAY;
            state.screenRefused();
            LOGGER.info("{} plays with sound only for now: this server has no room for another picture "
                    + "yet; its picture comes when there is.", describes);
            abandonPicture(refusalReason());
            return PictureRetake.NONE;
        }
        if (retryTaken()) return PictureRetake.REPLAY;
        return path == PictureState.OwnPath.AWAITING_PLACE && showing && takePlace() ? PictureRetake.REPLAY
                : PictureRetake.NONE;
    }

    // The copy is planned again under the server's switches as they are now, landing on another encoder or none.
    private boolean encoderSwitchedOff() {
        PictureCopy copy = pictureCopy();
        return copy != null && !stopped && state.encoderSwitchedOff(copy.encoderName(), planner.facts());
    }

    // A track waiting for a screen or a place whose picture is not yet known finds it once, off the encoder's thread,
    // so a picture that will be sent as it is starts without asking for a place.
    Waiting pictureMayStart(Finder finder) {
        Source source = runningSource != null ? runningSource : known;
        if (source == null && !formUnknown) {
            if (finding.compareAndSet(false, true)) find(finder);
            return Waiting.LOOKING;
        }
        return takePlace(source) ? Waiting.GO : Waiting.REFUSED;
    }

    private void find(Finder finder) {
        try {
            FINDERS.execute(() -> {
                try {
                    Source found = finder.find();
                    if (found != null) known = found;
                    else formUnknown = true;
                } catch (Exception | LinkageError e) {
                    formUnknown = true;
                    LOGGER.debug("{}'s picture could not be looked at before it starts: {}", describes,
                            reasons(e));
                }
            });
        } catch (RejectedExecutionException e) {
            formUnknown = true;
        }
    }

    // A picture sent as it is costs next to nothing, so it takes no place and is never made smaller or held out.
    boolean passesThrough(Source source) {
        return source.hasVideo()
                && passesThrough(source.passthrough(), planSource(source), planner.server());
    }

    // The source as the server weighs it for a copy, with the size of the screens it plays on.
    private Plan.Source planSource(Source source) {
        VideoSink sink = videoSink;
        CopyCodec.Room room = sink == null ? CopyCodec.Room.ANY : sink::watchersShow;
        return source.planSource().onScreens(target.formatHeight(SoundstageConfig.get().maxVideoHeight()),
                source.fullSize(target, copyCap())).watchedBy(room).refusing(state.refusedCopies());
    }

    static boolean passesThrough(Passthrough.Decision decision, Plan.Source source, Plan.Server server) {
        return decision != null && Plan.decide(decision, source, server).kind() == Plan.Kind.PASS;
    }

    private PicturePressure.Wish wish(Source source) {
        Plan plan = copyPlan(source);
        int cap = copyCap();
        PictureSize.Copy full = source == null ? target.copy(0, 0, cap) : source.fullSize(target, cap);
        double rate = frameRate(source);
        double seed = plan == null ? 0 : plan.seed();
        CopyPace.Path path = plan != null && plan.cardEncode() ? CopyPace.Path.CARD : CopyPace.Path.PROCESSOR;
        return new PicturePressure.Wish(perSecond(full, rate), full.equivalentHeight(), rate, seed, path,
                state.returning());
    }

    // How a copy of this source would be made, before any has been, on its screens and for its watchers: by the path
    // it is expected to cost on.
    private Plan copyPlan(Source source) {
        if (source == null || !source.hasVideo()) return null;
        return planner.plan(Passthrough.Decision.copy("a copy"), planSource(source));
    }

    private static double frameRate(Source source) {
        double rate = source == null ? 0 : source.frameRate();
        return rate > 0 ? Math.min(rate, PicturePressure.FRAME_RATE) : PicturePressure.FRAME_RATE;
    }

    private static long perSecond(PictureSize.Copy picture, double rate) {
        return Math.round(picture.pixels() * rate);
    }

    PicturePressure.Copy pressureCopy() {
        PictureSize.Copy picture = runPicture;
        Source source = runningSource;
        if (picture == null || source == null || stopped || copyFailed()) return null;
        double rate = frameRate(source);
        Plan plan = runPlan;
        boolean onCard = plan != null && plan.cardEncode();
        int cap = BandwidthRule.versionHeight(SoundstageConfig.get().maxVideoHeight(), budgetKbps());
        int bandwidth = state.bandwidthHeight();
        if (bandwidth > 0) cap = Math.min(cap, bandwidth);
        int step = state.stepHeight();
        PictureSize.Copy wanted = step > 0 && step < cap ? source.fullSize(target, cap) : picture;
        VideoSink sink = videoSink;
        // A copy this server makes is weighed with the others its encoder makes, whoever made what it is cut from.
        CopyPace.Path path = onCard ? CopyPace.Path.CARD : CopyPace.Path.PROCESSOR;
        return new PicturePressure.Copy(this, runGeneration, perSecond(picture, rate), picture.equivalentHeight(),
                Math.max(perSecond(wanted, rate), perSecond(picture, rate)),
                Math.max(wanted.equivalentHeight(), picture.equivalentHeight()), source.resizable(),
                sink == null ? 0 : sink.pictureAdmittedNanos(), pace.read(path));
    }

    // Once a second: the pictures this conversion has made against the film's rate, and what its process has cost.
    void sample() {
        notePace();
        sampleCost();
        publishPanel();
    }

    // What the panel and Stats read of this copy, made in one place once a second, so no line mixes two moments.
    record Panel(ServerVideoStats.Row row, NoPictureReason noPicture, double rate, boolean surround,
                 boolean soundOnly, Object owner) {}

    private volatile Panel panel;

    Panel panel() {
        return panel;
    }

    private void publishPanel() {
        ServerVideoStats.Row row = panelRow();
        VideoSink sink = videoSink;
        panel = new Panel(row, state.why(), row == null ? 0 : pictureRate(row.way()), carriesSurround(),
                soundOnlyCopy(), sink == null ? null : sink.panelOwner());
    }

    private void notePace() {
        Source source = runningSource;
        if (runPicture == null || source == null || stopped) return;
        long soundAt = madeMillis < 0 ? 0 : Math.max(0, madeMillis - runStartMillis);
        PictureCopy copy = pictureCopy();
        pace.note(System.nanoTime(), picturesMade.get() - runPicturesBase, copy != null && copy.fed(), soundAt,
                copy == null ? 0 : copy.backlogMillis(), aheadMillis(), frameRate(source));
    }

    private PictureCopy pictureCopy() {
        return current instanceof CopyingRun copying ? copying.copy() : null;
    }

    private boolean copyFailed() {
        PictureCopy copy = pictureCopy();
        return copy != null && copy.failure() != null;
    }

    // Once a second: what the copy's decoder and encoder have cost since the last look.
    private void sampleCost() {
        PictureCopy copy = pictureCopy();
        Plan plan = runPlan;
        if (copy == null || plan == null || !plan.copies()) {
            sampledCpuNanos = -1;
            return;
        }
        long cpu = copy.workNanos();
        long now = System.nanoTime();
        if (sampledCpuNanos >= 0 && now > sampledAtNanos) {
            long cost = Math.max(0, cpu - sampledCpuNanos);
            milliCores = (int) Math.min(Integer.MAX_VALUE, cost * 1000L / (now - sampledAtNanos));
        }
        sampledCpuNanos = cpu;
        sampledAtNanos = now;
    }

    // The processors' time this copy is using now, in thousandths of a processor.
    int milliCores() {
        return milliCores;
    }

    // A pass run made into a copy in the stream chosen for the room, at the size the run was given.
    CopyRun copying(Source source, CopyRun pass, PictureSize.Copy size) {
        Plan plan = startingPlan;
        VideoStream stream = plan != null && plan.copy() != null ? plan.copy() : VideoStream.H264;
        VideoSink sink = videoSink;
        if (sink != null) sink.copying(stream, size.width(), size.height());
        int lines = source.pictureLines();
        Plan.Source planned = source.planSource();
        PictureCopy.Input input = new PictureCopy.Input(planned.stream(), PictureSize.sixteenByNineWidth(lines), lines);
        PictureCopy.Target target = new PictureCopy.Target(stream, size.width(), size.height(),
                CopyCodec.kbps(stream.codec(), size.kbps()), plan == null || plan.cardEncode());
        PictureCopy.Opener opener = planner.facts().opener();
        return new CopyingRun(pass, input, target, opener == null ? ServerEncoders.INSTANCE : opener, describes);
    }

    // The encoder and codec a copy is made with, as the operators' view names it.
    private String copyEncoder(Plan plan) {
        if (!plan.copies() || plan.copy() == null) return "";
        CopyRun run = current;
        String encoder = run instanceof CopyingRun copying && copying.copy() != null
                ? copying.copy().encoderName() : "";
        String codec = plan.copy().codec().label() + (plan.copy().deep() ? " 10-bit" : "");
        return encoder.isEmpty() ? codec : codec + " (" + encoder + ")";
    }

    private ServerVideoStats.Row panelRow() {
        VideoSink sink = videoSink;
        Source source = runningSource;
        if (sink == null || source == null || stopped || !source.hasVideo()) return null;
        Plan plan = runPlan;
        boolean waiting = state.waiting();
        boolean made = plan != null && !waiting && state.runCarriesPicture();
        ServerVideoStats.Way way = !made ? ServerVideoStats.Way.SOUND_ONLY
                : plan.kind() == Plan.Kind.PASS ? source.fromProvider() ? ServerVideoStats.Way.PROVIDER
                : ServerVideoStats.Way.PASSED_THROUGH
                : plan.cardEncode() ? ServerVideoStats.Way.CARD : ServerVideoStats.Way.PROCESSOR;
        PictureSize.Copy picture = runPicture;
        ServerVideoStats.State shown = state.heldOut() ? ServerVideoStats.State.HELD_OUT
                : waiting ? ServerVideoStats.State.WAITING : ServerVideoStats.State.RUNNING;
        String reason = shown == ServerVideoStats.State.HELD_OUT ? state.heldReason()
                : shown == ServerVideoStats.State.WAITING ? state.waitingReason() : "";
        return new ServerVideoStats.Row(sink.panelKey(), sink.panelTitle(), way,
                made ? copyEncoder(plan) : "", source.pictureLines(),
                picture == null ? 0 : picture.width(), picture == null ? 0 : picture.height(),
                (int) Math.round(pace.speed() * 10), (int) Math.min(Integer.MAX_VALUE, aheadMillis()), milliCores,
                state.stepHeight(), shown, reason);
    }

    // The rate of the pictures this run makes or passes on, 0 when its source states none.
    private double pictureRate(ServerVideoStats.Way way) {
        Source source = runningSource;
        double stated = source == null ? 0 : source.statedFrameRate();
        boolean copied = way == ServerVideoStats.Way.PROCESSOR || way == ServerVideoStats.Way.CARD;
        return copied && stated > MAX_FRAME_RATE ? PicturePressure.FRAME_RATE : Math.max(0, stated);
    }

    // Why a run that wanted its picture plays sound only, as the display's card says it; NONE while it has one.
    NoPictureReason noPicture() {
        return state.why();
    }

    boolean soundOnlyCopy() {
        return current != null && !stopped && !state.runCarriesPicture();
    }

    boolean carriesSurround() {
        return current != null && !stopped && runCarriesSurround;
    }

    void request(PicturePressure.Decision decision) {
        request.set(decision);
    }

    private Step requested() {
        PicturePressure.Decision decision = request.getAndSet(null);
        PictureSize.Copy picture = runPicture;
        if (decision == null || stopped || picture == null) return Step.NONE;
        VideoSink sink = videoSink;
        String load = decision.reading() == null || !decision.reading().measured() ? ""
                : "; " + decision.reading().describe();
        switch (decision.change()) {
            case SHRINK -> {
                ServerActivity.SERVER.steppedDown();
                state.stepTo(decision.height());
                if (sink != null) sink.stepped(decision.height());
                LOGGER.info("{} is made smaller, from {}x{} to no more than {} lines, so the server's "
                        + "copies keep up with playback{}.", describes, picture.width(), picture.height(),
                        decision.height(), load);
                return Step.SMALLER;
            }
            case GROW -> {
                state.stepTo(decision.height());
                if (sink != null) sink.stepped(decision.height());
                LOGGER.info("{} is made larger, from {}x{} to {}, now that the server's copies have "
                        + "room{}.", describes, picture.width(), picture.height(),
                        decision.height() > 0 ? "no more than " + decision.height() + " lines" : "its displays' size",
                        load);
                return Step.LARGER;
            }
            case HOLD_OUT -> {
                ServerActivity.SERVER.heldOut();
                // The controller holds out the newest picture on the
                // path whose copies fell behind, which is this one's.
                Plan plan = runPlan;
                String path = plan != null && plan.cardEncode() ? "card" : "processor";
                state.holdOut("gui.soundstage.page.decoders.reason_held_" + path);
                releasePlace();
                LOGGER.info("{} plays with sound only for now: the server's copies cannot keep up "
                        + "even with every picture at the smallest size{}; its picture comes back when they can.",
                        describes, load);
                return Step.HELD_OUT;
            }
            default -> {
                return Step.NONE;
            }
        }
    }

    void releasePlace() {
        VideoSink sink = videoSink;
        if (sink != null) sink.releasePicturePlace();
    }

    boolean placeFreed() {
        if (stopped) return false;
        Source source = runningSource;
        return state.placeFreed(new Facing(source != null ? source : known));
    }

    // A picture given up for falling behind tries again once its wait is over and the server gives it a place.
    private boolean retryTaken() {
        if (stopped) return false;
        Source source = runningSource;
        return state.retryTaken(new Facing(source != null ? source : known), retry, System.nanoTime());
    }

    Step judgePace() {
        PictureSize.Copy picture = watchedPicture;
        PictureCopy copy = pictureCopy();
        if (picture != null && !stopped && copy != null && copy.failure() != null) {
            watchedPicture = null;
            PictureCopy.Target target = copy.target();
            PictureCopy.Lost lost = copy.lost();
            if (state.copyFailed(lost, target)) {
                String codec = target.stream().codec().label();
                String where = target.card() ? "graphics card" : "processor";
                if (lost == PictureCopy.Lost.REFUSED) {
                    LOGGER.debug("{} plans its copy again without {} on the {}: {}", describes, codec, where,
                            copy.failure());
                } else {
                    LOGGER.debug("{} plans its copy again: the decoder process was lost while it made {} on the {}: {}",
                            describes, codec, where, copy.failure());
                }
                return Step.REPLAN;
            }
            ServerActivity.SERVER.runFailed();
            LOGGER.warn("{} plays on with sound only: its copy could not be made: {}", describes, copy.failure());
            return Step.FAILED;
        }
        Step asked = requested();
        if (asked != Step.NONE) return asked;
        LocalAudioTrackExecutor playing = executor;
        if (picture == null || playing == null || stopped) return Step.NONE;
        long now = System.nanoTime();
        boolean late = picturesLate(now, playing.getPosition());
        if (!late) {
            if (!pace.behind()) return Step.NONE;
            if (PictureCopies.arbitrated(this)) return Step.NONE;
        }
        picturesLateSinceNanos = -1;
        watchedPicture = null;
        PictureCopies.steppedItself(this, runGeneration);
        String cause = behindBecause(late, pace.speed(), pace.picturesPerSecond());
        int next = PictureSize.stepBelow(picture);
        VideoSink sink = videoSink;
        if (next > 0) {
            ServerActivity.SERVER.steppedDown();
            state.stepTo(next);
            if (sink != null) sink.stepped(next);
            LOGGER.info("{} falls behind at {}x{}: {}. It is encoded again at {} lines.", describes,
                    picture.width(), picture.height(), cause, next);
            return Step.SMALLER;
        }
        // This track's retry and the next track try again from the size this one gave up at.
        int height = picture.equivalentHeight();
        if (sink != null) sink.stepped(height);
        state.lowerStep(height);
        ServerActivity.SERVER.gaveUp();
        SlowRetry schedule = retry;
        state.tooSlow(schedule, now);
        LOGGER.warn("{} falls behind even at the smallest picture size, {}x{}: {}. It plays on with sound only, and "
                + "its picture tries again in {} seconds if the server has room.", describes, picture.width(),
                picture.height(), cause, schedule.waitNanos() / 1_000_000_000L);
        return Step.NO_PICTURE;
    }

    // Why a copy is behind, in plain words for the log.
    private static String behindBecause(boolean late, double speed, double picturesPerSecond) {
        if (late) {
            return "its pictures were more than " + PICTURES_LATE_MILLIS + " ms behind the sound for "
                    + PICTURES_LATE_NANOS / 1_000_000_000L + " seconds";
        }
        if (picturesPerSecond <= 0) return "it is making no pictures";
        String rate = String.format(Locale.ROOT, "%.2f", speed);
        if (speed < 1) return "it is encoded more slowly than it plays (" + rate + " seconds of video a second)";
        return "it is encoded only a little faster than it plays (" + rate + " seconds of video a second), not fast "
                + "enough to stay ahead of playback";
    }

    static final long PICTURES_LATE_MILLIS = 500;
    static final long PICTURES_LATE_NANOS = 4_000_000_000L;

    private boolean picturesLate(long nowNanos, long positionMillis) {
        long pictures = copiedMillis();
        if (pictures < 0 || pictures >= positionMillis - PICTURES_LATE_MILLIS) {
            if (pictures >= 0) picturesLateSinceNanos = -1;
            return false;
        }
        long since = picturesLateSinceNanos;
        if (since < 0) {
            picturesLateSinceNanos = nowNanos;
            return false;
        }
        return nowNanos - since >= PICTURES_LATE_NANOS;
    }

    boolean heldBack() {
        return aheadMillis() >= CopyPace.FULL_AHEAD_MILLIS;
    }

    private long aheadMillis() {
        long made = copiedMillis();
        LocalAudioTrackExecutor playing = executor;
        if (made < 0 || playing == null) return 0;
        return Math.max(0, made - playing.getPosition());
    }

    // The sound made, less what a copy was given and has not made yet, which a card makes on its own thread: a stretch
    // of the film with no pictures holds nothing back.
    private long copiedMillis() {
        long made = madeMillis;
        if (made < 0) return -1;
        PictureCopy copy = runPicture == null ? null : pictureCopy();
        return copy == null ? made : made - copy.backlogMillis();
    }

    void givePictureUp() {
        state.givePictureUp();
    }

    boolean pictureGivenUp() {
        return state.pictureGivenUp();
    }

    // A copy failed, or none kept pace even at the smallest size; the latter tries again once the server has room.
    boolean pictureGivenUpForGood() {
        return state.pictureGivenUpForGood();
    }

    void giveCopyUp() {
        state.giveCopyUp();
        CopyRun running = current;
        if (running != null) running.abandon();
    }

    // Why the last place asked for was refused, for a card that says so.
    NoPictureReason refusalReason() {
        return state.refusalReason();
    }

    // Names why the picture is not coming, for the give-up that follows.
    void noPictureBecause(NoPictureReason reason) {
        state.noPictureBecause(reason);
    }

    void abandonPicture(NoPictureReason reason) {
        state.noPictureBecause(reason);
        abandonPicture();
    }

    void abandonPicture() {
        tellAbandoned(state.why());
    }

    private void tellAbandoned(NoPictureReason why) {
        VideoSink sink = videoSink;
        if (sink == null) return;
        try {
            sink.abandon(why);
        } catch (RuntimeException e) {
            LOGGER.error("The video sink failed while {} gave its picture up; its sound plays on.",
                    describes, e);
        }
    }

    boolean isStopped() {
        return stopped;
    }

    int copiesWithSound() {
        return copiesWithSound;
    }

    void play(LocalAudioTrackExecutor executor, Source source) {
        this.executor = executor;
        try {
            executor.executeProcessingLoop(() -> playFrom(runStart, executor, source), position -> {
                runStart = position;
                soundEndMillis = -1;
            });
        } finally {
            played();
        }
    }

    // A track that ends by itself is never stopped; with no sink to take away, nothing else would unlist it.
    void played() {
        played = true;
        if (videoSink == null) PictureCopies.unlisted(this);
    }

    private long resumePosition(LocalAudioTrackExecutor executor) {
        long heard = executor.getPosition();
        return soundEndMillis >= 0 && heard >= runStart && heard <= soundEndMillis ? heard : runStart;
    }

    // After a run that failed, the track plays on from where its sound got to, in the way `how` names.
    void playOn(LocalAudioTrackExecutor executor, Throwable failure, String how) {
        long resumeAt = resumePosition(executor);
        LOGGER.warn("{} plays on {}, from {} ms: {}", describes, how, resumeAt, reasons(failure));
        if (resumeAt > 0) executor.setPosition(resumeAt);
    }

    // The same after a run with a picture, unless the server held its picture out: then it waits for a place.
    void playOnWithoutPicture(LocalAudioTrackExecutor executor, Throwable failure) {
        if (!state.takeHeldOut()) {
            playOn(executor, failure, "with sound only");
            return;
        }
        long resumeAt = resumePosition(executor);
        state.awaitPlace();
        if (resumeAt > 0) executor.setPosition(resumeAt);
    }

    private void playFrom(long startMillis, LocalAudioTrackExecutor executor, Source source) throws Exception {
        long from = startMillis;
        while (true) {
            Ran ran = runOnce(from, executor, source);
            RunEnd end = ran.end();
            switch (ran.failure() == null ? source.ended(end) : source.failed(end, ran.failure())) {
                case END -> {
                    return;
                }
                case AGAIN -> {
                }
                case CONTINUE -> from = end.soundEndMillis();
            }
            if (Thread.currentThread().isInterrupted()) throw interruption();
        }
    }

    private Ran runOnce(long askedMillis, LocalAudioTrackExecutor executor, Source source)
            throws Exception {
        if (stopped) throw interruption();
        source.prepare();
        int run = ++generation;
        runGeneration = run;
        VideoSink sink = videoSink;
        SurroundBuffer surround = sink == null ? null : sink.surround();
        boolean wantSurround = surround != null && surround.wanted();
        PictureState.Run decided = state.decide(new Facing(source));
        Plan plan = decided.plan();
        boolean pass = decided.passes();
        boolean picture = decided.picture();
        runPicturesBase = picturesMade.get();
        runStream = decided.stream();
        if (!pass && sink != null) sink.passingThrough(null, 0, 0);
        if (sink != null) sink.parked(decided.parked());
        Sizing sizing = new Sizing(target, copyCap(), versionHeight());
        madeMillis = -1;
        picturesLateSinceNanos = -1;
        pace.restart();
        startingPlan = plan;
        CopyRun copy = source.start(askedMillis, sizing, wantSurround, picture);
        // The pictures are stamped from where the sound starts, which for a live stream is not where the track asked.
        long startMillis = copy.startsAt(askedMillis);
        runStartMillis = startMillis;
        if (pass) {
            ServerActivity.SERVER.passStarted();
        } else if (picture) {
            ServerActivity.SERVER.conversionStarted();
        }
        current = copy;
        runPlan = plan;
        sampledCpuNanos = -1;
        VideoStamper stamper = null;
        SurroundTap tap = null;
        try {
            PictureCopies.copying(this);
            if (stopped) copy.abandon();

            // A parked picture keeps the relay's run: its clock, start and subtitles go on, and a watcher is seen.
            VideoRun video = picture || decided.parked() ? new VideoRun(run, startMillis) : null;
            stamper = new VideoStamper(startMillis, video == null ? (ptsMillis, unit) -> { } : video::accept);
            RunListener timed = new Paced(stamper, startMillis);
            tap = wantSurround && source.hasSurroundTrack() ? new SurroundTap(surround, startMillis,
                    executor.getProcessingContext().configuration.getResamplingQuality()) : null;
            if (tap == null && surround != null) surround.clear();
            runCarriesSurround = tap != null;
            state.runCarries(picture);
            runningSource = source;
            watchedPicture = picture && !pass ? sizing.chosen() : null;
            runPicture = picture && !pass ? sizing.chosen() : null;
            if (picture && !pass) PictureCopies.started(this);
            CopyRun.Playing playing;
            try {
                playing = copy.play(timed, executor.getProcessingContext(), startMillis, describes, () -> madeMillis,
                        tap);
            } catch (IOException e) {
                if (!endedByItself(copy)) throw e;
                return new Ran(new RunEnd(startMillis, false, startMillis), e);
            }
            RuntimeException failure = null;
            try (AutoCloseable closing = playing) {
                if (video != null) video.begin();
                playing.provide();
                // A copy still making pictures when the feed ends hands them on before the run closes it.
                if (endedByItself(copy)) playing.flush();
            } catch (RuntimeException e) {
                watchedPicture = null;
                if (!endedByItself(copy)) throw interruption(e);
                ServerActivity.SERVER.runFailed();
                failure = e;
            }
            watchedPicture = null;
            if (failure == null && !endedByItself(copy)) throw interruption(null);

            if (video != null) video.end();
            boolean sound = stamper != null && stamper.heardAudio();
            long soundEnd = sound ? startMillis + stamper.audioMillis() : startMillis;
            return new Ran(new RunEnd(startMillis, sound, soundEnd), failure);
        } finally {
            milliCores = 0;
            if (!stopped) publishPanel();
            PictureCopies.copied(this);
            PictureCopies.ended(this);
            runPicture = null;
            watchedPicture = null;
            madeMillis = -1;
            if (stamper != null && stamper.heardAudio()) {
                soundEndMillis = Math.max(soundEndMillis, startMillis + stamper.audioMillis());
                copiesWithSound++;
            }
            current = null;
            runPlan = null;
            copy.close();
            if (tap != null) tap.close();
        }
    }

    private static boolean endedByItself(CopyRun copy) {
        return !copy.isAbandoned() && !Thread.currentThread().isInterrupted();
    }

    private Exception interruption() {
        return interruption(null);
    }

    private Exception interruption(Throwable cause) {
        if (state.givingUp() && !stopped) {
            return new IOException(state.why() == NoPictureReason.COPY_FAILED ? "its copy could not be made"
                    : "its picture could not keep up with real time");
        }
        InterruptedException interruption = new InterruptedException("a seek or a stop ended this copy");
        if (cause != null) interruption.initCause(cause);
        return interruption;
    }

    void seek(long position, LongConsumer seekTrack) {
        CopyRun interrupted = current;
        seekTrack.accept(position);
        if (interrupted != null) interrupted.abandon();
    }

    void stop(Runnable stopTrack) {
        stopTrack.run();
        stopped = true;
        panel = null;
        PictureCopies.unlisted(this);
        CopyRun running = current;
        if (running != null) running.abandon();
    }

    // The state's questions answered for one source: its picture, its viewers and the server's places.
    private final class Facing implements PictureState.Outside {
        private final Source source;

        Facing(Source source) {
            this.source = source;
        }

        @Override
        public boolean hasVideo() {
            return source.hasVideo();
        }

        @Override
        public boolean pictureOptional() {
            return source.pictureOptional();
        }

        @Override
        public int pictureLines() {
            return source.pictureLines();
        }

        @Override
        public Passthrough.Decision passthrough() {
            return source.passthrough();
        }

        @Override
        public Plan plan(Passthrough.Decision decision) {
            return planner.plan(decision, planSource(source));
        }

        @Override
        public boolean settled() {
            return planner.settled();
        }

        @Override
        public boolean pictureWanted() {
            return CopyRuns.this.pictureWanted();
        }

        @Override
        public boolean takePlace() {
            return CopyRuns.this.takePlace(source);
        }

        @Override
        public void releasePlace() {
            CopyRuns.this.releasePlace();
        }

        @Override
        public void abandon(NoPictureReason why) {
            tellAbandoned(why);
        }

        @Override
        public boolean unwatched() {
            VideoSink sink = videoSink;
            return sink != null && sink.unwatched();
        }

        @Override
        public boolean watched() {
            VideoSink sink = videoSink;
            return sink != null && sink.watched();
        }
    }

    private final class Paced implements RunListener {
        private final VideoStamper stamper;
        private final long startMillis;

        Paced(VideoStamper stamper, long startMillis) {
            this.stamper = stamper;
            this.startMillis = startMillis;
        }

        @Override
        public void onVideo(VideoAccessUnit unit) {
            picturesMade.incrementAndGet();
            stamper.onVideo(unit);
        }

        @Override
        public void onAudio(long pts90k, int samples) {
            stamper.onAudio(pts90k, samples);
            madeMillis = startMillis + stamper.audioMillis();
        }

        @Override
        public void onSoundDelay(long millis) {
            stamper.onSoundDelay(millis);
        }
    }

    private final class VideoRun {
        private final int generation;
        private final long startMillis;
        private VideoSink told;
        private boolean complained;

        VideoRun(int generation, long startMillis) {
            this.generation = generation;
            this.startMillis = startMillis;
        }

        void begin() {
            VideoSink sink = videoSink;
            if (sink != null) tell(sink);
        }

        void accept(long ptsMillis, VideoAccessUnit unit) {
            VideoSink sink = videoSink;
            if (sink == null) return;
            if (sink != told) tell(sink);
            call(() -> sink.accept(generation, ptsMillis, unit));
        }

        void end() {
            VideoSink sink = videoSink;
            if (sink != null && sink == told) call(() -> sink.end(generation));
        }

        private void tell(VideoSink sink) {
            told = sink;
            call(() -> sink.begin(generation, startMillis));
        }

        private void call(Runnable delivery) {
            try {
                delivery.run();
            } catch (RuntimeException e) {
                if (!complained) {
                    complained = true;
                    LOGGER.error("The video sink failed while {} played; its sound plays on.",
                            describes, e);
                }
            }
        }
    }

    static String reasons(Throwable failure) {
        Throwable first = failure instanceof FriendlyException && failure.getCause() != null
                ? failure.getCause() : failure;
        StringBuilder text = new StringBuilder();
        for (Throwable at = first; at != null && text.length() < 600; at = at.getCause()) {
            String message = at.getMessage() == null ? at.getClass().getSimpleName() : at.getMessage();
            Throwable cause = at.getCause();
            boolean repeated = cause != null && cause != at
                    && (message.equals(cause.toString()) || message.equals(cause.getMessage()));
            if (repeated) continue;
            if (!text.isEmpty()) text.append(" <- ");
            text.append(message);
            if (at.getCause() == at) break;
        }
        return LogText.withoutUrls(text.toString());
    }

    static boolean stopsShort(long length, long atMillis) {
        return length != Units.DURATION_MS_UNKNOWN && atMillis < length - SHORT_END_MARGIN_MILLIS;
    }
}
