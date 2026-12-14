package com.nachtraben.soundstage.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Holds a client's picture requests and lets them out no faster than the server answers, a quarter under its limit
// so that the delay between sending and arriving cannot push a window over it.
public final class ArtworkPacer {
    public static final int PACED_PER_WINDOW = ArtworkLimit.REQUESTS_PER_WINDOW * 3 / 4;

    private final int perWindow;
    private final long windowMillis;
    private final ArrayDeque<String> waiting = new ArrayDeque<>();
    private final Set<String> queued = new HashSet<>();
    private final ArrayDeque<Long> sent = new ArrayDeque<>();

    public ArtworkPacer() {
        this(PACED_PER_WINDOW, ArtworkLimit.WINDOW_MILLIS);
    }

    public ArtworkPacer(int perWindow, long windowMillis) {
        this.perWindow = perWindow;
        this.windowMillis = windowMillis;
    }

    public synchronized void add(String key) {
        if (queued.add(key)) waiting.addLast(key);
    }

    // A request the server told to come back goes in front, since it has waited longest.
    public synchronized void again(String key) {
        if (queued.add(key)) waiting.addFirst(key);
    }

    public synchronized List<String> due(long now) {
        while (!sent.isEmpty() && now - sent.peekFirst() >= windowMillis) sent.pollFirst();
        List<String> out = new ArrayList<>();
        while (sent.size() < perWindow && !waiting.isEmpty()) {
            String key = waiting.pollFirst();
            queued.remove(key);
            sent.addLast(now);
            out.add(key);
        }
        return out;
    }

    public synchronized boolean idle() {
        return waiting.isEmpty();
    }

    public synchronized void clear() {
        waiting.clear();
        queued.clear();
        sent.clear();
    }
}
