package com.nachtraben.soundstage.core;

public enum PlayState {
    PLAYING,
    PAUSED,
    LOADING;

    private static final PlayState[] ALL = values();

    public static PlayState of(boolean hasTrack, boolean paused, boolean waitingForSound) {
        if (!hasTrack || paused) return PAUSED;
        return waitingForSound ? LOADING : PLAYING;
    }

    // Without the server's word, or with its sound stalled, a display waits rather than claiming a pause.
    public static PlayState shown(PlayState server, boolean soundFlowing) {
        if (server == PAUSED || server == LOADING) return server;
        return soundFlowing ? PLAYING : LOADING;
    }

    public static PlayState byId(int id) {
        return id >= 0 && id < ALL.length ? ALL[id] : LOADING;
    }
}
