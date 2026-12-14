package com.nachtraben.soundstage.audio;

// A feed whose packets each hold a place in another timeline, told the timecode each one is played at here.
interface StampedFeed {
    byte[] poll(long playedAtMillis);
}
