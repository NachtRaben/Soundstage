package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.LiveEnd;
import com.nachtraben.soundstage.api.receiver.Broadcast;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

// When a broadcast starts and ends, and who is tuned in: the rules alone, apart from the game's receivers.
final class BroadcastLife<K, M> {
    static final String NOT_PLAYED = "The link could not be played";
    static final String NO_RECEIVER = "No receiver could play it";

    private final Map<K, M> members = new ConcurrentHashMap<>();
    // Receivers that moved off by a player's choice or a newer broadcast; they stay off when their chunk loads again.
    private final Set<K> movedOff = new HashSet<>();
    private final CompletableFuture<Broadcast> started = new CompletableFuture<>();
    private final Consumer<Runnable> later;
    private volatile Broadcast.State state = Broadcast.State.STARTING;
    private volatile boolean heard;

    // later runs a task on the server thread after the current change, so started() never completes inside the call.
    BroadcastLife(Consumer<Runnable> later) {
        this.later = later;
    }

    Broadcast.State state() {
        return state;
    }

    CompletableFuture<Broadcast> started() {
        return started;
    }

    void on() {
        if (state == Broadcast.State.STARTING) state = Broadcast.State.ON;
    }

    boolean wants(K receiver) {
        return state == Broadcast.State.ON && !movedOff.contains(receiver);
    }

    void joined(K receiver, M member) {
        members.put(receiver, member);
    }

    @Nullable M member(K receiver) {
        return members.get(receiver);
    }

    Collection<M> members() {
        return members.values();
    }

    // False when it was not a member; one that moved off by choice stays off, one that unloaded may join again.
    boolean left(K receiver, M member, LiveEnd reason) {
        if (!members.remove(receiver, member)) return false;
        if (reason != LiveEnd.RECEIVER_GONE && reason != LiveEnd.PAUSED) movedOff.add(receiver);
        return true;
    }

    // Nobody is tuned in any more, so the broadcast ends instead of fetching for no one.
    boolean deserted() {
        return state == Broadcast.State.ON && members.isEmpty();
    }

    // Its sound reached the receivers: started() completes, unless it ended first.
    void heard(Broadcast broadcast) {
        if (heard) return;
        heard = true;
        later.accept(() -> started.complete(broadcast));
    }

    boolean wasHeard() {
        return heard;
    }

    // The source's track ended by itself: before any sound it is a failure to play.
    @Nullable String sourceEnded() {
        return heard ? null : NOT_PLAYED;
    }

    // Ends once, handing back the members to tune out (null when it had ended); a failure reaches started() unless it
    // already completed.
    @Nullable List<M> end(@Nullable String failure) {
        if (state == Broadcast.State.ENDED) return null;
        state = Broadcast.State.ENDED;
        List<M> out = new ArrayList<>(members.values());
        members.clear();
        String why = failure != null ? failure : "The broadcast ended";
        later.accept(() -> started.completeExceptionally(new IllegalStateException(why)));
        return out;
    }
}
