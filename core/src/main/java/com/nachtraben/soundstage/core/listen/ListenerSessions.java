package com.nachtraben.soundstage.core.listen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

// Which streams this game holds open: one per item, shared by every receiver the server says this player hears
// playing it, kept a while after the last one stops so walking at the edge of hearing doesn't redial.
public final class ListenerSessions<R> {
    public static final long LINGER_NANOS = 15_000_000_000L;
    // The server repeats each announcement every second; this many missed means it stopped naming the receiver.
    public static final long QUIET_NANOS = 5_000_000_000L;

    public enum Heard { OPENS, JOINS, UNKNOWN }

    private static final class Session<R> {
        final Map<R, Long> heard = new HashMap<>();
        long emptySince = -1;
    }

    private final Predicate<String> known;
    private final Map<String, Session<R>> sessions = new HashMap<>();
    private final Map<R, String> keys = new HashMap<>();

    public ListenerSessions(Predicate<String> known) {
        this.known = known;
    }

    // The server named this receiver as playing the item to us. OPENS when this game has no stream for it yet.
    public synchronized Heard heard(String key, R receiver, long now) {
        if (!known.test(key)) {
            left(receiver, now);
            return Heard.UNKNOWN;
        }
        String before = keys.put(receiver, key);
        if (before != null && !before.equals(key)) drop(before, receiver, now);
        Session<R> session = sessions.get(key);
        Heard heard = session == null ? Heard.OPENS : Heard.JOINS;
        if (session == null) sessions.put(key, session = new Session<>());
        session.heard.put(receiver, now);
        session.emptySince = -1;
        return heard;
    }

    // The receiver stopped playing a fetched item for us: stopped, paused, changed, out of reach or gone.
    public synchronized void left(R receiver, long now) {
        String key = keys.remove(receiver);
        if (key != null) drop(key, receiver, now);
    }

    public synchronized String keyOf(R receiver) {
        return keys.get(receiver);
    }

    // The receivers to feed the item's sound to now.
    public synchronized List<R> receivers(String key, long now) {
        Session<R> session = sessions.get(key);
        if (session == null) return List.of();
        expire(key, session, now);
        return new ArrayList<>(session.heard.keySet());
    }

    // The items whose stream closes now: none of their receivers has been heard for the linger.
    public synchronized List<String> closing(long now) {
        List<String> closing = new ArrayList<>();
        for (Iterator<Map.Entry<String, Session<R>>> it = sessions.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Session<R>> entry = it.next();
            Session<R> session = entry.getValue();
            expire(entry.getKey(), session, now);
            if (session.emptySince >= 0 && now - session.emptySince >= LINGER_NANOS) {
                it.remove();
                closing.add(entry.getKey());
            }
        }
        return closing;
    }

    public synchronized boolean open(String key) {
        return sessions.containsKey(key);
    }

    // Every stream closes at once: leaving the world or its dimension.
    public synchronized List<String> clear() {
        List<String> all = new ArrayList<>(sessions.keySet());
        sessions.clear();
        keys.clear();
        return all;
    }

    private void drop(String key, R receiver, long now) {
        Session<R> session = sessions.get(key);
        if (session == null || session.heard.remove(receiver) == null) return;
        if (session.heard.isEmpty()) session.emptySince = now;
    }

    private void expire(String key, Session<R> session, long now) {
        long latest = -1;
        for (Iterator<Map.Entry<R, Long>> it = session.heard.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<R, Long> entry = it.next();
            if (now - entry.getValue() < QUIET_NANOS) continue;
            latest = Math.max(latest, entry.getValue() + QUIET_NANOS);
            it.remove();
            keys.remove(entry.getKey(), key);
        }
        if (latest >= 0 && session.heard.isEmpty()) session.emptySince = latest;
    }
}
