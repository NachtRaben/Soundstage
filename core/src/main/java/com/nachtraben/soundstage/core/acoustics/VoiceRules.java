package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner.Speaker;

// The engine's streaming sources, those kept for the game; a voice is taken after beating its holder by stealMarginDb
// for stealTicks ticks, fades over fadeTicks, and a receiver is sure of one while heard guaranteeDb over its floor.
public record VoiceRules(int streamingPool, int reservedForGame, int stealTicks, float stealMarginDb, int fadeTicks,
                         float guaranteeDb) {

    // The voices a client has for speakers when its engine gives Soundstage its whole pool.
    public int slots() {
        return slotsFor(streamingPool);
    }

    public int slotsFor(int streamingPool) {
        return Math.max(1, streamingPool - reservedForGame);
    }

    // Whether a receiver heard this far over its floor is sure of a voice, while the slots hold one for each.
    public boolean assures(double heardDb) {
        return heardDb >= guaranteeDb;
    }

    // What a fading voice's volume is multiplied by this tick.
    public float fadeGain(Speaker s) {
        // A fade begun under longer rules is held at full, never past it.
        return s.fadeTicks > 0 ? Math.min(1.0f, s.fadeTicks / (float) (fadeTicks + 1)) : 1.0f;
    }
}
