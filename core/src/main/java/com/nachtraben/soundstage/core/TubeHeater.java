package com.nachtraben.soundstage.core;

// A receiver's valve heaters: warm while it plays and cooling once it stops, whatever the music does, as real heaters
// are. The state is where the heaters stood at the last switch and when, so any later moment is worked out at once.
public final class TubeHeater {
    // One thermal constant both ways: the glow is near full about 20 s after switching on and gone about 5 s after off.
    public static final double TAU_SECONDS = 5.0;
    // The glow at working temperature, on the renderer's 0 to 1 scale.
    public static final float WORKING_GLOW = 0.6f;
    // Room temperature over the heater's working temperature, both absolute (about 300 K against 1000 K).
    static final double ROOM = 0.3;
    private static final double ROOM_RADIANCE = ROOM * ROOM * ROOM * ROOM;

    private record State(boolean on, double from, long since) {}

    private volatile State state;

    // The receiver started or stopped playing. The first call has no history to follow, so it starts settled.
    public void power(boolean on, long nanos) {
        State held = state;
        if (held == null) {
            state = new State(on, on ? 1.0 : 0.0, nanos);
        } else if (held.on != on) {
            state = new State(on, warmth(held, nanos), nanos);
        }
    }

    // How far the heaters are from room (0) to working temperature (1).
    public double warmth(long nanos) {
        State held = state;
        return held == null ? 0.0 : warmth(held, nanos);
    }

    // Their glow: radiated power, which goes as the fourth power of absolute temperature, against working glow.
    public float glow(long nanos) {
        double t = ROOM + (1.0 - ROOM) * warmth(nanos);
        double radiance = (t * t * t * t - ROOM_RADIANCE) / (1.0 - ROOM_RADIANCE);
        return (float) (WORKING_GLOW * Math.max(0.0, radiance));
    }

    private static double warmth(State held, long nanos) {
        double seconds = Math.max(0L, nanos - held.since) / 1e9;
        double keep = Math.exp(-seconds / TAU_SECONDS);
        return held.on ? 1.0 - (1.0 - held.from) * keep : held.from * keep;
    }
}
