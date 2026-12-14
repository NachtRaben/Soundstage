package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.RateMeter;

import java.util.random.RandomGenerator;

// The picture bytes sent to one viewer that its game has not yet read, wherever they wait on the way. The viewer
// echoes random markers put in its stream behind the pictures; it can only echo one it has read.
public final class ViewerBacklog {

    public static final long MARK_INTERVAL_NANOS = 250_000_000L;
    // While bytes are owed, a marker this old is sent again, so one lost echo cannot hold a viewer for good.
    public static final long REMARK_NANOS = 2_000_000_000L;
    public static final long NO_MARK = 0;
    // Markers not yet echoed, oldest first. When all are out the newest is replaced, so a deep backlog keeps the ones
    // its viewer reads next.
    static final int MARKS = 32;
    private static final long NEVER = Long.MIN_VALUE;

    private final long[] markers = new long[MARKS];
    private final long[] sentAtMark = new long[MARKS];
    private int oldest;
    private int out;
    private long sent;
    private long taken;
    private long markedSent;
    private long markedAt = NEVER;
    private final RateMeter rate = new RateMeter();

    // Counted before the bytes go out, so a marker the same relay sends later is read after them. Another receiver's
    // marker can overtake them by the one picture its relay has counted and not yet queued; the next marker settles it.
    public synchronized void sent(long bytes, long nowNanos) {
        if (bytes <= 0) return;
        sent += bytes;
        rate.add(bytes);
        rate.measure(nowNanos);
    }

    // A marker to send now, behind everything counted so far, or NO_MARK when nothing new was sent or one went lately.
    public synchronized long mark(long nowNanos, RandomGenerator random) {
        boolean stale = sent > taken && markedAt != NEVER && nowNanos - markedAt >= REMARK_NANOS;
        if (sent == markedSent && !stale) return NO_MARK;
        if (markedAt != NEVER && nowNanos - markedAt < MARK_INTERVAL_NANOS) return NO_MARK;
        long marker;
        do {
            marker = random.nextLong();
        } while (marker == NO_MARK);
        if (out == MARKS) out--;
        int at = (oldest + out) % MARKS;
        markers[at] = marker;
        sentAtMark[at] = sent;
        out++;
        markedSent = sent;
        markedAt = nowNanos;
        return marker;
    }

    // An unknown marker, or one older than the newest echoed, changes nothing; an echo retires the markers before it.
    public synchronized void echoed(long marker) {
        if (marker == NO_MARK) return;
        for (int i = 0; i < out; i++) {
            int at = (oldest + i) % MARKS;
            if (markers[at] == marker) {
                taken = Math.max(taken, sentAtMark[at]);
                oldest = (at + 1) % MARKS;
                out -= i + 1;
                return;
            }
        }
    }

    public synchronized long waiting() {
        return sent - taken;
    }

    // Every picture byte a second sent to this viewer, from all the receivers it watches.
    public synchronized long bytesPerSecond() {
        return rate.perSecond();
    }
}
