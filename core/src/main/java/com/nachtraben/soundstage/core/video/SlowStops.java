package com.nachtraben.soundstage.core.video;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// Where this computer stopped a receiver's picture for not keeping up, with its retry schedule, for its track: a
// receiver made again within the track keeps both; the next track or a changed decoder choice tries again.
public final class SlowStops<K> {

    private record Stop(int choices, int track, SlowRetry retry) {}

    private final Map<K, Stop> stops = new ConcurrentHashMap<>();

    public void stopped(K at, int choices, int track, SlowRetry retry) {
        stops.put(at, new Stop(choices, track, retry));
    }

    // The schedule of the stop kept for this track and choice, or null; a stop from another is dropped.
    public SlowRetry kept(K at, int choices, int track) {
        Stop stop = stops.get(at);
        if (stop == null) return null;
        if (stop.choices() == choices && stop.track() == track) return stop.retry();
        stops.remove(at, stop);
        return null;
    }

    // Any thread: what a page shows, whichever track the stop was made in.
    public boolean holds(K at, int choices) {
        Stop stop = stops.get(at);
        return stop != null && stop.choices() == choices;
    }

    public void forget(K at) {
        stops.remove(at);
    }

    public void clear() {
        stops.clear();
    }
}
