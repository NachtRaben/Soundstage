package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.PictureCopy;
import com.nachtraben.soundstage.core.video.StreamConfigs;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.backend.CopyPlanner;
import com.nachtraben.soundstage.core.video.backend.EncoderChoices;
import com.nachtraben.soundstage.core.video.backend.EncoderFacts;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armalib.media.MediaRuntime;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.DecoderProvider;
import dev.armadeus.armaweave.media.EncoderProvider;
import dev.armadeus.armaweave.media.Fallback;
import dev.armadeus.armaweave.media.FrameOutput;
import dev.armadeus.armaweave.media.Hardware;
import dev.armadeus.armaweave.media.MediaException;
import dev.armadeus.armaweave.media.VideoDecoder;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.VideoEncoder;
import dev.armadeus.armaweave.media.VideoEncoderConfig;
import dev.armadeus.armaweave.media.codec.Encoders;
import dev.armadeus.armaweave.media.process.DecoderProcess;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

// The decoder process's encoders and decoders for copies: encoders under this server's own switches (never a player's
// media page), decoders under the server's decoder list, their claims read off the game's thread once a picture asks.
final class ServerEncoders implements EncoderFacts, PictureCopy.Opener {

    static final ServerEncoders INSTANCE = new ServerEncoders();
    static final CopyPlanner PLANNER = new CopyPlanner(INSTANCE);

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final int PROBE_KBPS = 4000;
    // A decoder process that could not start is not started again for this long.
    static final long RETRY_NANOS = 60_000_000_000L;
    // Refusals already logged, each encoder and reason once; past this many a changing reason no longer grows it.
    private static final int MAX_TOLD = 64;

    private final ThreadPoolExecutor work = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), runnable -> DaemonThreads.create("Soundstage-Encoders", runnable));
    private final AtomicBoolean asking = new AtomicBoolean();
    // Null until the encoders are listed, and after a listing failed.
    private volatile Listing listing;
    private volatile boolean answered;
    private volatile long failedAtNanos;
    private volatile boolean failed;
    private final Set<String> told = ConcurrentHashMap.newKeySet();

    // One listing of a decoder process's encoders, with the server's choices it was made under and the switches they
    // gave the engine; a reader takes it once, so a row's state and its switch come from the same moment.
    private record Listing(DecoderProcess process, Encoders encoders, EncoderChoices choices,
                           DecoderProcess.Switches switches) {}

    private ServerEncoders() {
        work.allowCoreThreadTimeOut(true);
    }

    // The listing of the process running now, under the switches it was made with, or null while it is unknown.
    private Listing listing() {
        MediaRuntime host;
        try {
            host = ArmaMedia.host();
        } catch (RuntimeException | LinkageError e) {
            answered = true;
            return null;
        }
        if (!host.running() || !answered) {
            ask();
            return null;
        }
        try {
            Listing now = listing;
            if (now == null || host.process() != now.process()) {
                ask();
                return null;
            }
            followSettings(now);
            return now;
        } catch (MediaException | RuntimeException e) {
            return null;
        }
    }

    // A changed switch is applied to a list made afresh, never to the one being read.
    private void followSettings(Listing now) {
        if (!now.choices().madeFrom(SoundstageConfig.get().encodersOff())) ask();
    }

    private void ask() {
        if (failed && System.nanoTime() - failedAtNanos < RETRY_NANOS) return;
        if (!asking.compareAndSet(false, true)) return;
        work.execute(() -> {
            try {
                DecoderProcess now = ArmaMedia.host().process();
                Encoders encoders = Encoders.of(now);
                EncoderChoices choices = EncoderChoices.of(SoundstageConfig.get().encodersOff());
                DecoderProcess.Switches switches = switches(choices, encoders);
                encoders.apply(switches);
                Listing was = listing;
                if (was == null || was.process() != now) told.clear();
                listing = new Listing(now, encoders, choices, switches);
                failed = false;
                LOGGER.info("Copies of pictures can be encoded on the graphics card by {}, and on the "
                        + "processor by {}.", names(encoders, true), names(encoders, false));
            } catch (MediaException | RuntimeException | LinkageError e) {
                listing = null;
                if (!failed) {
                    LOGGER.warn("The media module's encoders could not be listed, so no copies are made; "
                            + "this is tried again each minute: {}", e.toString());
                }
                failed = true;
                failedAtNanos = System.nanoTime();
            } finally {
                answered = true;
                asking.set(false);
            }
        });
    }

    // The server's own choices, as the engine's switches; a pack's encoders are on while the pack is installed and on.
    private static DecoderProcess.Switches switches(EncoderChoices choices, Encoders encoders) {
        List<String> ids = new ArrayList<>();
        for (EncoderProvider provider : encoders.providers()) ids.add(provider.id());
        return DecoderProcess.Switches.builder().disabled(choices.disabled(ids)).build();
    }

    private static String names(Encoders encoders, boolean card) {
        StringBuilder out = new StringBuilder();
        for (EncoderProvider provider : encoders.providers()) {
            if (provider.hardware() != card || !provider.state().ready()) continue;
            if (!out.isEmpty()) out.append(", ");
            out.append(provider.id());
        }
        return out.isEmpty() ? "none" : out.toString();
    }

    // The card's or the processor's encoders this server's switches leave on, in the list's order.
    private static List<EncoderProvider> usable(Listing listing, boolean card) {
        List<EncoderProvider> out = new ArrayList<>();
        for (EncoderProvider provider : listing.encoders().providers()) {
            if (provider.hardware() == card && listing.switches().allows(provider.id())) out.add(provider);
        }
        return out;
    }

    @Override
    public boolean settled() {
        if (answered && !asking.get()) return true;
        listing();
        return answered && !asking.get();
    }

    // Answered from the listing in use, not the settings, so a copy starts again only once its next plan is made under
    // the new switches. Asked of each copy once a second, it asks the decoder process nothing.
    @Override
    public boolean switchedOn(String encoder) {
        Listing now = listing;
        if (now == null) return true;
        followSettings(now);
        return now.choices().leavesOn(encoder);
    }

    @Override
    public boolean cardEncodes(VideoStream stream, int width, int height) {
        Listing now = listing();
        return now != null
                && now.encoders().supports(config(stream, width, height, true)) == DecoderProvider.Support.HARDWARE;
    }

    @Override
    public boolean softwareEncodes(VideoStream stream, int width, int height) {
        return !softwareEncoder(stream, width, height).isEmpty();
    }

    private String softwareEncoder(VideoStream stream, int width, int height) {
        Listing now = listing();
        if (now == null) return "";
        VideoEncoderConfig config = config(stream, width, height, false);
        for (EncoderProvider provider : usable(now, false)) {
            if (provider.supports(config) == DecoderProvider.Support.SOFTWARE) return provider.id();
        }
        return "";
    }

    @Override
    public boolean cardDecodes(VideoStream stream, int width, int height) {
        try {
            MediaRuntime host = ArmaMedia.host();
            if (!host.running()) return false;
            return ServerDecoders.of(host).supports(StreamConfigs.config(stream, null, width, height))
                    == DecoderProvider.Support.HARDWARE;
        } catch (MediaException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    // The card decoder this stream would open scales its pictures to the encoder's size (NVDEC does).
    @Override
    public boolean cardScales(VideoStream stream, int width, int height) {
        if (stream == null) return false;
        try {
            MediaRuntime host = ArmaMedia.host();
            if (!host.running()) return false;
            VideoDecoderConfig config = StreamConfigs.config(stream, null, width, height);
            for (DecoderProvider provider : ServerDecoders.of(host).providers()) {
                if (provider.supports(config) == DecoderProvider.Support.HARDWARE) return provider.scalesOutput();
            }
            return false;
        } catch (MediaException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    // The card decoder this stream would open also turns it into 8-bit SDR for an encoder: depth and HDR tone map.
    @Override
    public boolean cardConverts(VideoStream stream, int width, int height) {
        if (stream == null) return false;
        try {
            MediaRuntime host = ArmaMedia.host();
            if (!host.running()) return false;
            VideoDecoderConfig config = StreamConfigs.config(stream, null, width, height);
            for (DecoderProvider provider : ServerDecoders.of(host).providers()) {
                if (provider.supports(config) == DecoderProvider.Support.HARDWARE) return provider.convertsOutput();
            }
            return false;
        } catch (MediaException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public PictureCopy.Opener opener() {
        return this;
    }

    @Override
    public boolean processRuns() {
        try {
            MediaRuntime host = ArmaMedia.host();
            return !host.isClosed() && PictureCopy.runsAgain(host.status());
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public DecoderProcess.Status processStatus() {
        try {
            return ArmaMedia.host().status();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static VideoEncoderConfig config(VideoStream stream, int width, int height, boolean card) {
        return PictureCopy.encoderConfig(new PictureCopy.Target(stream, width, height, PROBE_KBPS, card));
    }

    // The running decoder process's id, else -1. Asking never starts one.
    long decoderPid() {
        try {
            DecoderProcess.Status status = ArmaMedia.host().status();
            long pid = status == null ? -1 : status.pid();
            return pid > 0 ? pid : -1;
        } catch (RuntimeException | LinkageError e) {
            return -1;
        }
    }

    // The encoders for the operators' decoders page, the processor's then the card's, with the module's state and
    // whether this server's own list leaves each on, both from one listing.
    List<ServerVideoStats.Encoder> rows() {
        Listing now = listing();
        if (now == null) return List.of();
        List<ServerVideoStats.Encoder> rows = new ArrayList<>();
        addRows(rows, now, false);
        addRows(rows, now, true);
        return rows;
    }

    private static void addRows(List<ServerVideoStats.Encoder> rows, Listing listing, boolean card) {
        for (EncoderProvider provider : listing.encoders().providers()) {
            if (provider.hardware() != card) continue;
            String codecs = codecs(provider);
            DecoderProvider.State state = provider.state();
            boolean possible = state.code() != DecoderProvider.State.Code.UNSUPPORTED;
            if (!listing.choices().listed(provider.id(), card, !codecs.isEmpty(), possible)) continue;
            boolean pack = provider.kind() == DecoderProvider.ProviderKind.PACK;
            rows.add(listing.choices().row(provider.id(), pack, card, codecs, engine(state.code()), state.reason()));
        }
    }

    private static EncoderChoices.Engine engine(DecoderProvider.State.Code code) {
        return switch (code) {
            case READY -> EncoderChoices.Engine.READY;
            case NEEDS_PACK -> EncoderChoices.Engine.NEEDS_PACK;
            case DISABLED -> EncoderChoices.Engine.DISABLED;
            default -> EncoderChoices.Engine.FAILED;
        };
    }

    private static String codecs(EncoderProvider provider) {
        StringBuilder out = new StringBuilder();
        for (Codec codec : provider.codecs()) {
            if (!codec.isVideo()) continue;
            if (!out.isEmpty()) out.append(", ");
            out.append(label(codec));
        }
        return out.toString();
    }

    private static String label(Codec codec) {
        return codec == Codec.AVC ? "H.264" : codec.name();
    }

    // A refusal is logged once for each reason and encoder, or path where the process chose among its encoders; the
    // track's next plan then tries another way.
    void refused(@Nullable String encoder, boolean card, String codec, String reason) {
        String who = (card ? "graphics card's" : "processor's")
                + (encoder == null ? " encoders" : " encoder " + encoder);
        if (told.size() >= MAX_TOLD || !told.add(who + '\n' + reason)) {
            LOGGER.debug("The {} refused again to copy a video to {}: {}", who, codec, reason);
            return;
        }
        LOGGER.info("The {} could not copy a video to {}: {}. The server makes such copies another way where it can, "
                + "else plays them with sound only.", who, codec, reason);
    }

    @Override
    public VideoDecoder decoder(VideoDecoderConfig config, VideoEncoderConfig fit) throws MediaException {
        MediaRuntime host = ArmaMedia.host();
        DecoderProcess.Status before = host.status();
        try {
            return ServerDecoders.of(host).openVideo(config, FrameOutput.yuv().fittedTo(fit), Fallback.NEXT_KEYFRAME);
        } catch (MediaException e) {
            if (PictureCopy.answeredByProcess(before, host.status())) throw e;
            throw new PictureCopy.Unanswered(String.valueOf(e.getMessage()), e);
        }
    }

    // Opened once, on the first encoder of the copy's own path: the process then tries the switched-on encoders
    // after it in order, and the config's card or processor preference keeps out those of the other path.
    @Override
    public VideoEncoder encoder(VideoEncoderConfig config) throws MediaException {
        Listing now = listing();
        if (now == null) throw new PictureCopy.Unanswered("the server's encoders are not known yet", null);
        boolean onCard = config.hardware() != Hardware.PREFER_SOFTWARE;
        for (EncoderProvider provider : usable(now, onCard)) {
            if (provider.supports(config) == DecoderProvider.Support.NO) continue;
            MediaRuntime host = ArmaMedia.host();
            DecoderProcess.Status before = host.status();
            try {
                return provider.openVideo(config);
            } catch (MediaException e) {
                if (!PictureCopy.answeredByProcess(before, host.status())) {
                    throw new PictureCopy.Unanswered(String.valueOf(e.getMessage()), e);
                }
                throw refusal(onCard, config, String.valueOf(e.getMessage()));
            }
        }
        throw refusal(onCard, config, "no encoder on the " + (onCard ? "graphics card" : "processor") + " takes "
                + config.codecString());
    }

    private PictureCopy.Refused refusal(boolean onCard, VideoEncoderConfig config, String why) {
        refused(null, onCard, label(config.codec()), why);
        return new PictureCopy.Refused(why);
    }
}
