package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.api.receiver.Broadcast;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// The broadcasts that have not ended, so a receiver that loads can join the one whose selection holds it.
final class ReceiverBroadcasts {
    private static final List<ReceiverBroadcast> ACTIVE = new CopyOnWriteArrayList<>();

    private ReceiverBroadcasts() {
    }

    static Broadcast start(ReceiverSelection selection, String link) {
        ReceiverBroadcast broadcast = new ReceiverBroadcast(selection, link == null ? "" : link.strip());
        ACTIVE.add(broadcast);
        broadcast.begin();
        return broadcast;
    }

    static List<Broadcast> active() {
        return new ArrayList<>(ACTIVE);
    }

    static void ended(ReceiverBroadcast broadcast) {
        ACTIVE.remove(broadcast);
    }

    // The newest broadcast takes a receiver, so a receiver that loads joins the newest that selects it.
    static void loaded(ReceiverHandle receiver) {
        for (int i = ACTIVE.size() - 1; i >= 0; i--) {
            ReceiverBroadcast broadcast = ACTIVE.get(i);
            if (broadcast.wants(receiver)) {
                broadcast.join(receiver);
                return;
            }
        }
    }

    static @Nullable Broadcast tunedTo(ReceiverHandle receiver) {
        for (ReceiverBroadcast broadcast : ACTIVE) {
            if (broadcast.tunes(receiver)) return broadcast;
        }
        return null;
    }

    // The server stops: every broadcast ends, and no receiver starts what it would go back to. Their legs end when the
    // answers are run, once every receiver has stopped.
    static List<Runnable> serverStopping() {
        List<Runnable> legs = new ArrayList<>();
        ServerStop.each(List.copyOf(ACTIVE), broadcast -> legs.add(broadcast.serverStopping()), "closing a broadcast");
        ACTIVE.clear();
        return legs;
    }
}
