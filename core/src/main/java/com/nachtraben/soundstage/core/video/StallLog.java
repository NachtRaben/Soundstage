package com.nachtraben.soundstage.core.video;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class StallLog {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    public static final long MIN_MILLIS = 250;
    static final long INTERVAL_NANOS = 10_000_000_000L;

    private static final QuietLog<String> QUIET = new QuietLog<>(INTERVAL_NANOS);

    private StallLog() {
    }

    // One line per stage in ten seconds, so a long stutter does not flood the log.
    public static void note(String stage, String name, String position, long millis) {
        long held = QUIET.tryLog(stage, System.nanoTime());
        if (held < 0) return;
        LOGGER.info("{} for {} stalled for {} ms at {}{}.", stage, name, millis, position,
                held > 0 ? " (" + held + " more stalls in the last 10 s were not logged)" : "");
    }

    public static void waited(String stage, String name, String position, long millis) {
        if (millis >= MIN_MILLIS) note(stage, name, position, millis);
    }
}
