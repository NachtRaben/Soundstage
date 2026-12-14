package com.nachtraben.soundstage.core;

// The receiver's master gain as each frame came, by sequence: a reader at the heard position gets the gain that sound
// carries, not a volume the speakers have yet to play.
public final class PlayedMasters {
    private final TraceBuffer gains = new TraceBuffer(PcmRing.RETAINED_FRAMES);

    public void record(long sequence, float gain) {
        gains.record(sequence, new float[]{gain});
    }

    // The gain of the frame heard, or `latest` for a position no frame here covers.
    public float at(double heard, float latest) {
        float[] held = heard < 0 ? null : gains.frame((long) Math.floor(heard));
        return held != null ? held[0] : latest;
    }

    public void clear() {
        gains.clear();
    }
}
