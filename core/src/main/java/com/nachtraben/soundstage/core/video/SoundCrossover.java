package com.nachtraben.soundstage.core.video;

// Once a library film's picture is given up, moves its sound to a sound-only stream so no unseen picture is made.
// The full stream plays on until the new one, opened beside it, has sound at the playing position.
public final class SoundCrossover {
    // A sound-only stream without sound by then is given up, and the film keeps its full stream without its picture.
    public static final long LATE_NANOS = 20_000_000_000L;

    public enum State {
        FULL,
        OPENING,
        READY,
        SOUND,
        REFUSED
    }

    public enum Retake {
        AS_ASKED,
        HOLD,
        NOW
    }

    private State state = State.FULL;
    private long openingSinceNanos;
    private long fromMillis;
    private boolean held;

    // The picture was given up for good while the full stream plays: true when a sound-only stream is to be opened
    // now, from positionMillis. Only once per play: a refused crossover is not tried again.
    public synchronized boolean pictureGivenUp(long nowNanos, long positionMillis) {
        if (state != State.FULL) return false;
        state = State.OPENING;
        openingSinceNanos = nowNanos;
        fromMillis = Math.max(0, positionMillis);
        return true;
    }

    // The sound-only stream opened with its sound, or failed. False when nothing waits for it any more: the caller
    // closes it.
    public synchronized boolean opened(boolean withSound) {
        if (state != State.OPENING) return false;
        state = withSound ? State.READY : State.REFUSED;
        return withSound;
    }

    // The once-a-second question, with whether the run asked to start again. A retake waits while the sound-only
    // stream opens; it goes ahead once that stream has its sound, or once it failed or came late.
    public synchronized Retake retake(boolean asked, long nowNanos) {
        if (state == State.OPENING && nowNanos - openingSinceNanos >= LATE_NANOS) state = State.REFUSED;
        if (state == State.OPENING) {
            held |= asked;
            return Retake.HOLD;
        }
        boolean due = state == State.READY || held && state == State.REFUSED;
        held = false;
        return due ? Retake.NOW : Retake.AS_ASKED;
    }

    // A run without its picture starts: whether it plays from the sound-only stream. A ready stream is moved to here,
    // and one still opening is waited for, as a seek during the crossover takes it rather than restart the full one.
    public synchronized boolean soundRun() {
        if (state == State.READY) state = State.SOUND;
        return state == State.SOUND || state == State.OPENING;
    }

    // The run took the sound-only stream it waited for or opened, or none came, and the full stream plays on.
    public synchronized boolean took(boolean withSound) {
        if (state == State.OPENING || state == State.READY || state == State.SOUND) {
            state = withSound ? State.SOUND : State.REFUSED;
        }
        return state == State.SOUND;
    }

    // A run with its picture starts: the full stream opens again at the run's start, and a later give-up crosses again.
    public synchronized void pictureBack() {
        state = State.FULL;
        held = false;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized long fromMillis() {
        return fromMillis;
    }
}
