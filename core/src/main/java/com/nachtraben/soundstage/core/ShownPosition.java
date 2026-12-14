package com.nachtraben.soundstage.core;

// Shared by the encoder's thread, which reports the sound it sends, and the threads that show the position.
public final class ShownPosition {

    private long target = -1;
    private int seeks;

    public synchronized void seek(long target) {
        this.target = Math.max(0, target);
        seeks++;
    }

    // seeksBefore: the count when the sound was taken from the track, so sound taken before a later seek never ends it.
    public synchronized void played(int seeksBefore, long position) {
        if (seeksBefore == seeks && target >= 0 && position >= target) target = -1;
    }

    public synchronized void clear() {
        target = -1;
    }

    public synchronized boolean waiting() {
        return target >= 0;
    }

    public synchronized int seeks() {
        return seeks;
    }

    public synchronized long shown(long position) {
        return target >= 0 ? target : position;
    }
}
