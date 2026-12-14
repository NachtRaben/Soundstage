package com.nachtraben.soundstage.client.armaweave;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

// One costly thing shared by every page that shows it: made for the first holder, closed with the last, and never
// made for a holder that may not have it.
public final class SharedHold<S, H> {
    private final Consumer<S> close;
    private final List<H> holders = new ArrayList<>();
    private S value;

    public SharedHold(Consumer<S> close) {
        this.close = close;
    }

    // A holder that may no longer have it lets go of what it held.
    public S hold(H holder, BooleanSupplier allowed, Supplier<S> open) {
        if (!allowed.getAsBoolean()) {
            release(holder);
            return null;
        }
        if (value == null) value = open.get();
        if (!holders.contains(holder)) holders.add(holder);
        return value;
    }

    public void release(H holder) {
        if (!holders.remove(holder) || !holders.isEmpty() || value == null) return;
        S was = value;
        value = null;
        close.accept(was);
    }

    public S value() {
        return value;
    }

    // Oldest first.
    public List<H> holders() {
        return List.copyOf(holders);
    }
}
