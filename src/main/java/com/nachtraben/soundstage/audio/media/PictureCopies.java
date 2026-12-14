package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PicturePressure;
import com.nachtraben.soundstage.core.video.ProcessorLoad;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PictureCopies {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final Set<CopyRuns> RUNNING = ConcurrentHashMap.newKeySet();

    private static final Set<CopyRuns> COPYING = ConcurrentHashMap.newKeySet();

    // What the panel and Stats read: each run from its first copy until its track stops, since a copy can finish
    // reading seconds before playback reaches the end of what it read.
    private static final Set<CopyRuns> LISTED = ConcurrentHashMap.newKeySet();

    private static volatile ProcessorLoad processors;

    private static final PicturePressure PRESSURE =
            new PicturePressure(Runtime.getRuntime().availableProcessors());

    private static final AtomicBoolean TICKING = new AtomicBoolean();

    private static final PictureAdmission.Room ROOM = new PictureAdmission.Room() {
        @Override
        public boolean copiesHeldBack() {
            return allHeldBack();
        }

        @Override
        public boolean everyCopyHeldBack() {
            for (CopyRuns runs : COPYING) {
                if (!runs.heldBack()) return false;
            }
            return true;
        }
    };

    private static boolean tickFailed;

    private static volatile ProcessorLoad.Reading lastReading = ProcessorLoad.Reading.NONE;

    public static ProcessorLoad.Reading lastReading() {
        return lastReading;
    }

    static List<CopyRuns> listed() {
        List<CopyRuns> out = new ArrayList<>(LISTED.size());
        for (CopyRuns runs : LISTED) {
            if (runs.isStopped()) LISTED.remove(runs);
            else out.add(runs);
        }
        return out;
    }

    static int pictureCopies() {
        return RUNNING.size();
    }

    private PictureCopies() {
    }

    static void started(CopyRuns runs) {
        RUNNING.add(runs);
        ServerActivity.SERVER.converting(RUNNING.size());
        tickEverySecond();
    }

    static void ended(CopyRuns runs) {
        RUNNING.remove(runs);
    }

    static void copying(CopyRuns runs) {
        COPYING.add(runs);
        LISTED.add(runs);
        tickEverySecond();
    }

    static void copied(CopyRuns runs) {
        COPYING.remove(runs);
    }

    static void unlisted(CopyRuns runs) {
        LISTED.remove(runs);
    }

    public static PictureAdmission.Room room() {
        return ROOM;
    }

    public static boolean allHeldBack() {
        for (CopyRuns runs : RUNNING) {
            if (!runs.heldBack()) return false;
        }
        return true;
    }

    public static PicturePressure pressure() {
        return PRESSURE;
    }

    // Whether the controller, not the copy, answers for it when it falls behind.
    static boolean arbitrated(CopyRuns runs) {
        return PRESSURE.arbitrates(System.nanoTime(), runs);
    }

    // A game hosting its own world shares its process with its rendering, so only the programs count there.
    private static ProcessorLoad processors() {
        ProcessorLoad known = processors;
        if (known != null) return known;
        boolean insideAGame;
        try {
            insideAGame = Platform.isClient();
        } catch (RuntimeException | LinkageError e) {
            insideAGame = false;
        }
        known = insideAGame ? ProcessorLoad.ofTheServerInsideAGame(PictureCopies::programProcessors)
                : ProcessorLoad.ofThisProcess(ServerEncoders.INSTANCE::decoderPid);
        processors = known;
        return known;
    }

    private static double programProcessors() {
        double thousandths = 0;
        for (CopyRuns runs : COPYING) thousandths += runs.milliCores();
        return thousandths / 1000;
    }

    static void steppedItself(CopyRuns runs, int run) {
        PRESSURE.outside(System.nanoTime(), runs, run);
    }

    public static void tickEverySecond() {
        if (!TICKING.compareAndSet(false, true)) return;
        ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(
                DaemonThreads.named("Soundstage-Pictures"));
        ticker.scheduleWithFixedDelay(() -> {
            if (!stopsIdle(ticker)) tick();
        }, 1, 1, TimeUnit.SECONDS);
        // A reading left from before the ticker last stopped would answer the place asked for now.
        tick();
    }

    // With no copy left the ticker stops; a copy starting meanwhile finds it stopped and starts another, or keeps it.
    private static boolean stopsIdle(ScheduledExecutorService ticker) {
        if (!COPYING.isEmpty() || !RUNNING.isEmpty()) return false;
        TICKING.set(false);
        if (COPYING.isEmpty() && RUNNING.isEmpty() || !TICKING.compareAndSet(false, true)) {
            ticker.shutdown();
            return true;
        }
        return false;
    }

    private static void tick() {
        try {
            for (CopyRuns runs : COPYING) runs.sample();
            List<PicturePressure.Copy> copies = new ArrayList<>();
            for (CopyRuns runs : RUNNING) {
                PicturePressure.Copy copy = runs.pressureCopy();
                if (copy != null) copies.add(copy);
            }
            ProcessorLoad.Reading reading = processors().read();
            lastReading = reading;
            PicturePressure.Decision decision = PRESSURE.tick(System.nanoTime(), reading, copies);
            if (decision.key() instanceof CopyRuns runs) runs.request(decision);
        } catch (RuntimeException | LinkageError e) {
            if (!tickFailed) {
                tickFailed = true;
                LOGGER.error("The server's picture sizes could not be weighed against its processors; "
                        + "later failures are not logged.", e);
            }
        }
    }
}
