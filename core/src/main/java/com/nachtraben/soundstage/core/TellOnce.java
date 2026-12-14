package com.nachtraben.soundstage.core;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

// Who holds the latest of something sent once to each listener: a new listener needs it, and after it changes every
// listener does again. One who stops listening is forgotten, so coming back means being told again.
public final class TellOnce<P> {
    private final Set<P> told = new HashSet<>();
    private long stamp = Long.MIN_VALUE;
    private Collection<P> lastListeners;

    // A round with what is current and who listens now; true when what is told changed since the last round. The
    // listeners are never changed once handed over, so the same collection again holds no one to forget.
    public boolean begin(long current, Collection<P> listeners) {
        boolean changed = current != stamp;
        if (changed) {
            stamp = current;
            told.clear();
        }
        if (listeners != lastListeners) told.retainAll(listeners);
        lastListeners = listeners;
        return changed;
    }

    // Between rounds, as while nothing is sent: whoever no longer listens is forgotten, and told again on coming back.
    public void keep(Collection<P> listeners) {
        told.retainAll(listeners);
    }

    // True once per listener per change: that listener, one of this round's, is to be told now.
    public boolean needs(P listener) {
        return told.add(listener);
    }
}
