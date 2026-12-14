package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.EndReason;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

// What add-ons hear of one receiver's tracks: a track starts once first heard, may pause and resume, and ends once.
// A carried track (a reconnect, a replay for the picture) stays the track the listeners know.
final class PlaybackReport {
    interface Sink {
        void started(AudioTrack track, Start start);

        void paused(AudioTrack track, Start start);

        void resumed(AudioTrack track, Start start);

        void ended(AudioTrack track, Start start, EndReason reason);
    }

    private final Sink sink;
    private AudioTrack current;
    private AudioTrack playing;
    private Start start;
    private boolean heard;
    private boolean paused;
    private AudioTrack carry;
    private AudioTrack starting;
    private Start startingAs;

    PlaybackReport(Sink sink) {
        this.sink = sink;
    }

    // A change is about to start track (or to let the current, unheard track be heard): how it started.
    synchronized void starting(AudioTrack track, Start how) {
        if (knows(track) && !heard) {
            start = how;
            return;
        }
        starting = track;
        startingAs = how;
    }

    // The next start of next continues the current track rather than being a track of its own.
    synchronized void carry(AudioTrack next) {
        carry = next;
    }

    synchronized void started(AudioTrack track, boolean playerPaused) {
        if (track == null) return;
        if (track == carry && current != null) {
            carry = null;
            playing = track;
            if (!playerPaused) resumed();
            return;
        }
        carry = null;
        if (current != null && heard) sink.ended(current, start, EndReason.REPLACED);
        current = track;
        playing = track;
        start = track == starting ? startingAs : Start.NEXT;
        starting = null;
        startingAs = null;
        paused = playerPaused;
        heard = !playerPaused;
        if (heard) sink.started(current, start);
    }

    synchronized void pausedNow() {
        if (current == null || paused) return;
        paused = true;
        if (heard) sink.paused(current, start);
    }

    synchronized void resumedNow() {
        resumed();
    }

    private void resumed() {
        if (current == null || (!paused && heard)) return;
        paused = false;
        if (!heard) {
            heard = true;
            sink.started(current, start);
        } else {
            sink.resumed(current, start);
        }
    }

    // The track stopped being the receiver's; a second end for it, or one for a track already replaced, is ignored.
    synchronized void ended(AudioTrack track, EndReason reason) {
        if (current == null || !knows(track)) return;
        // The object a carry replaces ends as LavaPlayer swaps it; the track the listeners know goes on.
        if (reason == EndReason.REPLACED && carry != null && track == playing && track != carry) return;
        if (heard) sink.ended(current, start, reason);
        current = null;
        playing = null;
        carry = null;
        start = null;
        heard = false;
        paused = false;
    }

    // True when the track is the one listeners know and has been heard, so letting it play is not a start.
    synchronized boolean heard(@Nullable AudioTrack track) {
        return heard && knows(track);
    }

    private boolean knows(@Nullable AudioTrack track) {
        return track != null && current != null && (track == current || track == playing || track == carry);
    }

    synchronized @Nullable AudioTrack current() {
        return current;
    }

    // Who added the track, while it is the one listeners know.
    synchronized @Nullable UUID addedBy(@Nullable AudioTrack track) {
        return start != null && knows(track) ? start.addedBy() : null;
    }
}
