package com.nachtraben.soundstage.client.video.media;

import com.nachtraben.soundstage.client.audio.QuietExit;
import com.nachtraben.soundstage.core.video.VideoCapabilities;
import com.nachtraben.soundstage.core.video.VideoStream;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armalib.media.MediaRuntime;
import dev.armadeus.armaweave.media.DecoderProvider;
import dev.armadeus.armaweave.media.MediaException;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.codec.Decoders;
import dev.armadeus.armaweave.media.play.PresenterOptions;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.media.play.VideoPresenter;
import dev.armadeus.armaweave.media.proof.Report;
import dev.armadeus.armaweave.media.settings.MediaSettings;
import dev.armadeus.armaweave.media.widgets.MediaPanel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.List;
import java.util.function.LongSupplier;

public final class MediaVideo {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final long LOOK_NANOS = 1_000_000_000L;
    private static final ExecutorService WORKER =
            Executors.newSingleThreadExecutor(DaemonThreads.named("Soundstage-Video-Decoders"));
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private static volatile VideoCapabilities claimed;
    private static volatile Report report;
    private static volatile boolean deepShown;
    private static volatile int generation;
    private static volatile boolean startFailed;
    private static final DecoderChecks CHECKS = new DecoderChecks();
    private static long lookedAt;
    private static Report cachedFor;
    private static boolean cachedDeep;
    private static VideoCapabilities cached;

    private MediaVideo() {
    }

    // Every client tick: at most once a second, off the game's thread, starts the decoders, follows the player's
    // choices on the media page and runs the proofs again when they change.
    public static void tick(boolean deep) {
        deepShown = deep;
        long now = System.nanoTime();
        if (now - lookedAt < LOOK_NANOS || !BUSY.compareAndSet(false, true)) return;
        lookedAt = now;
        WORKER.execute(() -> {
            try {
                look();
            } catch (Exception e) {
                if (!startFailed) {
                    QuietExit.unlessClosing(() -> LOGGER.warn("this computer's video decoders could not start", e));
                }
                startFailed = true;
            } finally {
                BUSY.set(false);
            }
        });
    }

    private static void look() throws Exception {
        MediaRuntime host = ArmaMedia.host();
        MediaSettings settings = host.settings();
        startFailed = false;
        long print = fingerprint(settings);
        boolean deep = deepShown;
        if (CHECKS.settingsChanged(print)) {
            generation++;
            LOGGER.debug("this computer's video decoders or their settings changed (choice {})",
                    generation);
        }
        if (CHECKS.claimStale(print, deep)) {
            claimed = ModuleCapabilities.claimed(host.decoders()::supports, deep);
            CHECKS.claimed(print, deep);
        }
        // A change made while a check ran is checked once that one ends.
        int check = CHECKS.startCheck(print, System.nanoTime());
        if (check == 0) return;
        host.check().whenComplete((r, e) -> {
            if (!CHECKS.ended(check)) return;
            if (r != null) report = r;
            else LOGGER.warn("this computer's video decoders could not be checked", e);
        });
    }

    private static long fingerprint(MediaSettings settings) {
        long h = System.identityHashCode(settings);
        h = h * 31 + settings.order().hashCode();
        for (DecoderProvider p : settings.providers()) {
            h = h * 31 + p.id().hashCode();
            h = h * 31 + (settings.on(p) ? 1 : 0);
            h = h * 31 + p.state().code().ordinal();
        }
        return h;
    }

    public static VideoPresenter open(VideoDecoderConfig config, LongSupplier clockNanos, VideoPresenter.Events events,
                                      PresenterOptions options) {
        Decoders decoders;
        try {
            decoders = ArmaMedia.host().decoders();
        } catch (MediaException e) {
            decoders = new Decoders(List.of());
        }
        return new VideoPresenter(decoders, config, clockNanos, events, options);
    }

    // Whether any decoder the decoders page lists is switched on: the page's own lines, so both say the same.
    public static boolean anyOn() {
        try {
            for (MediaPanel.Line line : new MediaPanel(ArmaMedia.host().settings(), () -> { }).getProviders()) {
                if (line.enabled()) return true;
            }
        } catch (MediaException e) {
            return false;
        }
        return false;
    }

    // What the server is told: only what the proofs showed, so null until they have run.
    public static synchronized VideoCapabilities proven() {
        Report r = report;
        if (r == null) return null;
        boolean deep = deepShown;
        if (r != cachedFor || deep != cachedDeep) {
            cached = ModuleCapabilities.proven(r, deep);
            cachedFor = r;
            cachedDeep = deep;
        }
        return cached;
    }

    // The proofs once they have run, the providers' own claims before; null while the decoders are still starting.
    public static VideoCapabilities known() {
        VideoCapabilities proven = proven();
        return proven != null ? proven : claimed;
    }

    public static boolean decodes(VideoStream stream) {
        return ModuleCapabilities.decodes(known(), stream);
    }

    // Changes with the player's choices on the media page, so a running picture moves to them at its next keyframe.
    public static int generation() {
        return generation;
    }
}
