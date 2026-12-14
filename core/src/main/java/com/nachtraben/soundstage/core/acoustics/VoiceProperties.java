package com.nachtraben.soundstage.core.acoustics;

// One voice's source properties, handed from the main thread to the sound thread as one immutable record. The sound
// thread is given a record only when it differs from the last one it took, so a steady tick writes nothing.
public final class VoiceProperties {
    public enum Offer { SAME, CHANGED, RESTART }

    private volatile SourceProperties current;
    private SourceProperties taken;

    // The main thread. A record that turns the exponent falloff off is refused: the voice starts again on a fresh
    // source, as the writer never gives a live source reference distance 0. The width and the cone are written.
    public Offer offer(SourceProperties planned) {
        SourceProperties held = current;
        if (planned == null || planned == held) return Offer.SAME;
        if (held != null && turnsOff(planned, held)) return Offer.RESTART;
        current = planned;
        return Offer.CHANGED;
    }

    public SourceProperties current() {
        return current;
    }

    // The sound thread: the record to write, or null while the last one taken is still the current one.
    public SourceProperties take() {
        SourceProperties next = current;
        if (next == taken) return null;
        taken = next;
        return next;
    }

    public static boolean turnsOff(SourceProperties next, SourceProperties held) {
        return held.falloff() == SourceProperties.Falloff.EXPONENT
                && next.falloff() != SourceProperties.Falloff.EXPONENT;
    }
}
