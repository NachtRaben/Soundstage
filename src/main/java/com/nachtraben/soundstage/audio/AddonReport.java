package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.api.receiver.Track;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.util.PlayerMessage;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

// A load an add-on asked for: answered with the tracks added or why none were, on the server thread after add returned.
final class AddonReport implements LoadReport {
    // Loads still out when the server stops are answered then, so no add-on waits on a load that will never land.
    private static final Set<AddonReport> OPEN = ConcurrentHashMap.newKeySet();

    private final CompletableFuture<List<Track>> answer = new CompletableFuture<>();

    AddonReport() {
        OPEN.add(this);
    }

    CompletableFuture<List<Track>> answer() {
        return answer;
    }

    static void serverStopping() {
        for (AddonReport report : List.copyOf(OPEN)) report.fail("The server is stopping");
    }

    @Override
    public StartCause cause() {
        return StartCause.ADDON;
    }

    @Override
    public void refused(PlayerText text) {
        fail(PlayerMessage.of(text).getString());
    }

    @Override
    public void notLoaded(TrackScheduler scheduler, PlayerText text) {
        fail(PlayerMessage.of(text).getString());
    }

    @Override
    public void dropped(String reason) {
        fail(reason);
    }

    @Override
    public void queued(AudioTrack track, int placement) {
        added(List.of(track));
    }

    @Override
    public void playing(AudioTrack track) {
        added(List.of(track));
    }

    @Override
    public void queuedAll(List<AudioTrack> tracks) {
        added(tracks);
    }

    @Override
    public void truncated(TrackScheduler scheduler, List<AudioTrack> tracks, int available, String name) {
        added(tracks);
    }

    private void added(List<AudioTrack> tracks) {
        if (!OPEN.remove(this)) return;
        List<Track> added = new ArrayList<>(tracks.size());
        for (AudioTrack track : tracks) added.add(ApiTracks.of(track, null));
        List<Track> answered = List.copyOf(added);
        ReceiverHooks.later(() -> answer.complete(answered));
    }

    private void fail(String why) {
        if (!OPEN.remove(this)) return;
        ReceiverHooks.later(() -> answer.completeExceptionally(new IllegalStateException(why)));
    }
}
