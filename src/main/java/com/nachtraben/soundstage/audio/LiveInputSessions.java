package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.LiveEnd;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LiveInputSessions {

    private static final Map<UUID, LiveInputSession> BY_SHARER = new ConcurrentHashMap<>();

    private LiveInputSessions() {
    }

    // The sharer's previous share ends only once this one has taken its place, even if it went quiet at once, so a
    // refused start changes nothing; on the same receiver the takeover ended it, elsewhere it is cut here.
    static boolean start(LiveInputSession session, String title, Start start) {
        if (!session.scheduler().takeOver(new LiveInputTrack(session, title), start)) {
            session.end(LiveEnd.STOPPED);
            return false;
        }
        LiveInputSession previous = BY_SHARER.put(session.sharer(), session);
        if (session.ended()) BY_SHARER.remove(session.sharer(), session);
        if (previous != null && previous != session) previous.end(LiveEnd.REPLACED);
        return true;
    }

    public static void stop(UUID sharer, LiveEnd reason) {
        LiveInputSession session = BY_SHARER.get(sharer);
        if (session != null) {
            session.end(reason);
        }
    }

    static void endAllFor(TrackScheduler scheduler, LiveEnd reason) {
        for (LiveInputSession session : List.copyOf(BY_SHARER.values())) {
            if (session.scheduler() == scheduler) {
                session.end(reason);
            }
        }
    }

    public static void forgetAll() {
        ServerStop.each(List.copyOf(BY_SHARER.values()), session -> session.end(LiveEnd.SERVER_STOPPING),
                "ending a share");
        BY_SHARER.clear();
    }

    static void forget(LiveInputSession session) {
        if (session.sharer() != null) BY_SHARER.remove(session.sharer(), session);
    }
}
