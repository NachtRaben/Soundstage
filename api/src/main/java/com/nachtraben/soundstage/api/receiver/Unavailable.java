package com.nachtraben.soundstage.api.receiver;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;

final class Unavailable implements Receivers, Selection {
    @Override
    public boolean available() {
        return false;
    }

    @Override
    public Selection all() {
        return this;
    }

    @Override
    public Selection in(String dimension) {
        return this;
    }

    @Override
    public Selection near(String dimension, double x, double y, double z, double radius) {
        return this;
    }

    @Override
    public Selection of(Collection<ReceiverKey> keys) {
        return this;
    }

    @Override
    public Receiver at(ReceiverKey key) {
        return null;
    }

    @Override
    public List<Broadcast> broadcasts() {
        return List.of();
    }

    @Override
    public void onServerThread(Runnable task) {
    }

    @Override
    public List<Receiver> receivers() {
        return List.of();
    }

    @Override
    public boolean contains(ReceiverKey key) {
        return false;
    }

    @Override
    public Selection where(Predicate<Receiver> filter) {
        return this;
    }

    @Override
    public int stop(String reason) {
        return 0;
    }

    @Override
    public int pause(String reason) {
        return 0;
    }

    @Override
    public int resume() {
        return 0;
    }

    @Override
    public int skip(String reason) {
        return 0;
    }

    @Override
    public int clearQueue(String reason) {
        return 0;
    }

    @Override
    public Broadcast broadcast(String link) {
        return new Broadcast() {
            @Override
            public String link() {
                return link;
            }

            @Override
            public State state() {
                return State.ENDED;
            }

            @Override
            public CompletionStage<Broadcast> started() {
                return CompletableFuture.failedFuture(new IllegalStateException("Receivers are not available here"));
            }

            @Override
            public List<Receiver> receivers() {
                return List.of();
            }

            @Override
            public void end() {
            }
        };
    }
}
