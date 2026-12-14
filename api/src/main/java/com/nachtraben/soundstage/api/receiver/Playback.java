package com.nachtraben.soundstage.api.receiver;

/** What a receiver is doing now. Constants may be added within 1.x; treat one you do not know as {@link #STOPPED}. */
public enum Playback {
    /** A track plays and its sound reaches the receiver's hearers. */
    PLAYING,
    /** A track is held at its place and resumes from there. */
    PAUSED,
    /** Nothing is playing; the queue may still hold tracks. */
    STOPPED
}
