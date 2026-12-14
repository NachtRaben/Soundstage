package com.nachtraben.soundstage.audio;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

// Broadcasts close first, so a receiver leaving one changes nothing, and every receiver saves and stops before any leg
// or share ends, so no end starts a track. Then the receivers are torn down.
final class ServerStop {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private ServerStop() {
    }

    // closeBroadcasts answers what ends each broadcast's legs. One receiver's or broadcast's failure is logged, and the
    // rest still stop.
    static void run(Supplier<List<Runnable>> closeBroadcasts, Collection<Runnable> saveReceivers, Runnable endShares,
                    Runnable tearDown) {
        List<Runnable> endLegs = new ArrayList<>();
        each(List.of(closeBroadcasts), close -> endLegs.addAll(close.get()), "closing the broadcasts");
        each(saveReceivers, Runnable::run, "a receiver's last save");
        each(endLegs, Runnable::run, "ending a broadcast's legs");
        each(List.of(endShares), Runnable::run, "ending the shares");
        each(List.of(tearDown), Runnable::run, "tearing the receivers down");
    }

    static <T> void each(Iterable<T> items, Consumer<T> step, String what) {
        for (T item : items) {
            try {
                step.accept(item);
            } catch (RuntimeException e) {
                LOGGER.error("The server's stop failed at {}; the rest of the sound still stops", what, e);
            }
        }
    }
}
