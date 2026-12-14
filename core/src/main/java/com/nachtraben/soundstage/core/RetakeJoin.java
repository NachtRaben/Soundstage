package com.nachtraben.soundstage.core;

// The server's own retake starts its track again where the sound already is, and the clients keep what they were sent:
// the new run's sound joins theirs, so no speaker drops its queue or starts again.
public final class RetakeJoin {
    public enum Take {
        // Sent, and the retake goes on: the old run's sound from before it noticed the seek.
        SEND,
        // Left out: sound the clients already hold, or a frame the old run read ahead of the seek.
        DROP,
        // Sent, and the retake is over: the new run's sound carries on from the last frame sent.
        JOINED,
        // The retake is over and this frame is a jump like any other: too much was left out for a join.
        JUMP
    }

    // The old run hands over a frame or two after the seek; a longer run ahead is where the track really is.
    static final int STRAY_FRAMES = 5;
    // At most what a client's ring holds, 3 s.
    static final int HELD_FRAMES = 150;

    private final long jumpMillis;
    private boolean restarted;
    private int ahead;
    private int behind;
    private int sent;

    public RetakeJoin(long jumpMillis) {
        this.jumpMillis = jumpMillis;
    }

    public Take take(long lastSentMillis, long timecodeMillis) {
        long step = timecodeMillis - lastSentMillis;
        if (step <= 0) {
            restarted = true;
            return ++behind > HELD_FRAMES ? Take.JUMP : Take.DROP;
        }
        if (step > AudibleClock.FRAME_MILLIS + jumpMillis) return ++ahead > STRAY_FRAMES ? Take.JUMP : Take.DROP;
        // A new run that starts exactly one frame on reads like the
        // old run's sound: 3 s of it ends the join all the same.
        return restarted || ++sent > HELD_FRAMES ? Take.JOINED : Take.SEND;
    }
}
