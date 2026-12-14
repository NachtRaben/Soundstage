package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.addon.Addons;

import com.nachtraben.soundstage.api.receiver.Broadcast;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.Selection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

// A rule over the loaded receivers, asked afresh each time, so a receiver that loads later can be in it.
final class ReceiverSelection implements Selection {
    private final String addonId;
    private final Predicate<Receiver> rule;

    ReceiverSelection(String addonId, Predicate<Receiver> rule) {
        this.addonId = addonId;
        this.rule = rule;
    }

    boolean matches(Receiver receiver) {
        return rule.test(receiver);
    }

    @Override
    public List<Receiver> receivers() {
        ReceiverDirectory.onServerThread();
        List<Receiver> out = new ArrayList<>();
        for (ReceiverHandle handle : ReceiverDirectory.loaded()) {
            if (rule.test(handle)) out.add(handle);
        }
        return out;
    }

    @Override
    public boolean contains(ReceiverKey key) {
        for (Receiver receiver : receivers()) {
            if (receiver.key().equals(key)) return true;
        }
        return false;
    }

    @Override
    public Selection where(Predicate<Receiver> filter) {
        if (filter == null) return this;
        return new ReceiverSelection(addonId, rule.and(receiver -> passes(filter, receiver)));
    }

    // Asked inside a receiver's tick too: a filter that throws leaves the receiver out, as a gate that throws allows.
    private boolean passes(Predicate<Receiver> filter, Receiver receiver) {
        try {
            return filter.test(receiver);
        } catch (Throwable t) {
            Addons.warn(addonId, "receiver filter", t.toString());
            return false;
        }
    }

    private int each(Consumer<Receiver> control) {
        List<Receiver> chosen = receivers();
        for (Receiver receiver : chosen) control.accept(receiver);
        return chosen.size();
    }

    @Override
    public int stop(String reason) {
        return each(receiver -> receiver.stop(reason));
    }

    @Override
    public int pause(String reason) {
        return each(receiver -> receiver.pause(reason));
    }

    @Override
    public int resume() {
        return each(Receiver::resume);
    }

    @Override
    public int skip(String reason) {
        return each(receiver -> receiver.skip(reason));
    }

    @Override
    public int clearQueue(String reason) {
        return each(receiver -> receiver.clearQueue(reason));
    }

    @Override
    public Broadcast broadcast(String link) {
        ReceiverDirectory.onServerThread();
        return ReceiverBroadcasts.start(this, link);
    }
}
