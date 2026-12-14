package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.core.PlayerText;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;

import java.util.List;
import java.util.concurrent.Executor;

// Where a link's load on a receiver is told how it went: the player who asked, or the add-on that asked. Exactly one
// call ends each load.
interface LoadReport {
    // Who asked, which the start gates hear as the cause.
    StartCause cause();

    // Turned away before anything was fetched.
    void refused(PlayerText text);

    // Fetched, and nothing could be added: not found, failed, or the queue is full.
    void notLoaded(TrackScheduler scheduler, PlayerText text);

    // Nothing was added, and the player has been told already or there is nobody to tell; reason is for an add-on.
    void dropped(String reason);

    // A fault inside Soundstage ended the load.
    default void failed(Throwable e) {
        dropped("The load failed: " + e);
    }

    // Lands a load on the server thread; a fault there still ends its report, so an add-on is never left waiting.
    static void land(Executor server, LoadReport report, Runnable landing) {
        server.execute(() -> {
            try {
                landing.run();
            } catch (Throwable e) {
                report.failed(e);
                throw e;
            }
        });
    }

    // One track waits in the queue, put where placement says.
    void queued(AudioTrack track, int placement);

    // One track plays at once.
    void playing(AudioTrack track);

    // A playlist's tracks, all of them taken.
    void queuedAll(List<AudioTrack> tracks);

    // A playlist of which only these tracks fit, of the available ones; name is the playlist's.
    void truncated(TrackScheduler scheduler, List<AudioTrack> tracks, int available, String name);
}
