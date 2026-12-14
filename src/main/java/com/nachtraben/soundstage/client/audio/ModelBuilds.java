package com.nachtraben.soundstage.client.audio;

// Which build of the server's model sets may be swapped in: only the newest started on this connection, once it lands.
final class ModelBuilds {
    private int started;
    private int landed;

    // New sets arrived: every build before this one is stale, and so are the models held until it lands.
    int start() {
        return ++started;
    }

    // True when the build is still the newest, whose models are then the ones held.
    boolean land(int build) {
        if (build != started) return false;
        landed = build;
        return true;
    }

    // Whether the models held were built from the sets held.
    boolean current() {
        return landed == started;
    }

    // Leaving: a build still running is for the old connection, and the jar's own models match the jar's own sets.
    void reset() {
        landed = ++started;
    }
}
