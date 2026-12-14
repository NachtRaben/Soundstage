package com.nachtraben.soundstage.core.video;

import java.util.ArrayDeque;
import java.util.Iterator;

// How one conversion is doing, measured the same way whether the processor, a graphics card or an add-on's server
// makes it: the pictures it makes a second against the film's own rate, and how far ahead of playback it is.
public final class CopyPace {

    // A copy only gets this far ahead by being faster than real time, so its reader holding it back is the pace test.
    public static final long FULL_AHEAD_MILLIS = 3_000;

    public static final long WINDOW_NANOS = 4_000_000_000L;

    public static final double KEEP_UP_SPEED = 1.2;

    // A conversion given its first picture may take this long to make one before making none counts as falling behind.
    public static final long START_GRACE_NANOS = 10_000_000_000L;

    public enum Path {
        PROCESSOR,
        CARD,
        PROVIDER
    }

    public record Reading(Path path, double filmRate, double picturesPerSecond, double speed, long aheadMillis,
                          boolean behind) {
        public boolean heldBack() {
            return aheadMillis >= FULL_AHEAD_MILLIS;
        }

        public static Reading of(Path path, double filmRate, long aheadMillis, boolean behind) {
            return new Reading(path, filmRate, 0, 0, aheadMillis, behind);
        }
    }

    private record Note(long nanos, long pictures, long progressMillis) {}

    private final ArrayDeque<Note> notes = new ArrayDeque<>();
    private long firstNanos = -1;
    private long fedNanos = -1;
    private boolean held;
    private double filmRate = PicturePressure.FRAME_RATE;
    private long aheadMillis;
    private long pictures;
    private double picturesPerSecond;
    private double speed;
    private boolean behind;

    public synchronized void restart() {
        notes.clear();
        firstNanos = -1;
        fedNanos = -1;
        held = false;
        pictures = 0;
        picturesPerSecond = 0;
        speed = 0;
        aheadMillis = 0;
        behind = false;
    }

    // One look at a conversion: the pictures it made, whether it was given any, the sound it made (from where the copy
    // started), how far in film time it is behind what it was given, and how far ahead of playback it is.
    public synchronized void note(long nanos, long pictures, boolean fed, long soundMillis, long backlogMillis,
                                  long aheadMillis, double filmRate) {
        this.pictures = pictures;
        this.aheadMillis = aheadMillis;
        this.filmRate = filmRate > 0 ? filmRate : PicturePressure.FRAME_RATE;
        // Until a copy makes sound or a picture its stream is still starting (a seek, a library's restart), and
        // playback waits with it: nothing is late yet.
        if (firstNanos < 0) {
            if (soundMillis <= 0 && pictures <= 0) {
                behind = false;
                return;
            }
            firstNanos = nanos;
        }
        if (fed && fedNanos < 0) fedNanos = nanos;
        // The window opens at the first picture, so the wait for it is never read as a slow conversion.
        if (pictures <= 0) {
            notes.clear();
            speed = 0;
            picturesPerSecond = 0;
            behind = fedNanos >= 0 && nanos - fedNanos >= START_GRACE_NANOS;
            return;
        }
        // A window never spans a hold's start or end: a copy its reader holds back makes pictures at real time.
        boolean holding = aheadMillis >= FULL_AHEAD_MILLIS;
        if (holding != held) {
            notes.clear();
            held = holding;
        }
        // Timed by what it was given, so a stretch of the film with no pictures is not a copy falling behind.
        long progress = Math.max(0, soundMillis - backlogMillis);
        notes.addLast(new Note(nanos, pictures, progress));
        while (notes.size() > 2) {
            Iterator<Note> it = notes.iterator();
            it.next();
            if (nanos - it.next().nanos() < WINDOW_NANOS) break;
            notes.removeFirst();
        }
        Note first = notes.peekFirst();
        long span = nanos - first.nanos();
        if (span < WINDOW_NANOS) {
            behind = false;
            return;
        }
        speed = (progress - first.progressMillis()) * 1e6 / span;
        picturesPerSecond = (pictures - first.pictures()) * 1e9 / span;
        behind = !holding && speed < KEEP_UP_SPEED;
    }

    public synchronized Reading read(Path path) {
        return new Reading(path, filmRate, picturesPerSecond, speed, aheadMillis, behind);
    }

    public synchronized boolean behind() {
        return behind;
    }

    public synchronized double speed() {
        return speed;
    }

    public synchronized double picturesPerSecond() {
        return picturesPerSecond;
    }
}
