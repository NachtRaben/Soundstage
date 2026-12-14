package com.nachtraben.soundstage.core;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ArtworkLimit {
    public static final int REQUESTS_PER_WINDOW = 96;
    public static final long WINDOW_MILLIS = 4000;

    public enum Answer {
        ADMITTED,
        LATER,
        IGNORED
    }

    private record Window(long start, int admitted, int refused) {}

    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();

    // A refused request is told to come back, but only as many times as the limit itself, so a client looping on
    // requests costs the server no more replies than it would have answered.
    public Answer admit(UUID player, long now) {
        Answer[] answer = new Answer[1];
        windows.compute(player, (id, window) -> {
            if (window == null || now - window.start() >= WINDOW_MILLIS) {
                answer[0] = Answer.ADMITTED;
                return new Window(now, 1, 0);
            }
            if (window.admitted() < REQUESTS_PER_WINDOW) {
                answer[0] = Answer.ADMITTED;
                return new Window(window.start(), window.admitted() + 1, window.refused());
            }
            if (window.refused() < REQUESTS_PER_WINDOW) {
                answer[0] = Answer.LATER;
                return new Window(window.start(), window.admitted(), window.refused() + 1);
            }
            answer[0] = Answer.IGNORED;
            return window;
        });
        return answer[0];
    }

    public void forget(UUID player) {
        windows.remove(player);
    }
}
