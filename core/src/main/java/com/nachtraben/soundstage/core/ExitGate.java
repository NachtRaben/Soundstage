package com.nachtraben.soundstage.core;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class ExitGate {

    private final AtomicBoolean closing = new AtomicBoolean();
    private final BooleanSupplier stoppedElsewhere;

    public ExitGate() {
        this(() -> false);
    }

    // The media host can stop before the exit reaches this gate; a failure after that is the exit's too.
    public ExitGate(BooleanSupplier stoppedElsewhere) {
        this.stoppedElsewhere = stoppedElsewhere;
    }

    public boolean close() {
        return closing.compareAndSet(false, true);
    }

    public void open() {
        closing.set(false);
    }

    // Runs the action unless the game is leaving, so a failure caused by the exit itself is dropped in one place.
    public boolean runIfAdmitted(Runnable action) {
        if (!admits() || stoppedElsewhere.getAsBoolean()) return false;
        action.run();
        return true;
    }

    public boolean admits() {
        return !closing.get();
    }
}
