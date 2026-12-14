package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.EndReason;
import com.nachtraben.soundstage.core.PlayerText;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

// What a receiver's scheduler tells the add-ons, and the one question it asks them before any start.
public interface ReceiverEvents {
    ReceiverEvents NONE = new ReceiverEvents() {
    };

    // The refusal of the gates for a track about to be heard, or null when every gate allows it.
    default @Nullable PlayerText refusal(AudioTrack track, Start start) {
        return null;
    }

    // Tells the player who asked, or with none the receiver's page (else the player who last started it).
    default void refused(TrackScheduler scheduler, Start start, PlayerText text) {
    }

    default void started(AudioTrack track, Start start) {
    }

    default void paused(AudioTrack track, @Nullable UUID addedBy) {
    }

    default void resumed(AudioTrack track, @Nullable UUID addedBy) {
    }

    default void ended(AudioTrack track, @Nullable UUID addedBy, EndReason reason) {
    }

    default void queued(long entryId, AudioTrack track, @Nullable UUID addedBy) {
    }
}
