package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.api.receiver.ActionGate;
import com.nachtraben.soundstage.api.receiver.ActionRequest;
import com.nachtraben.soundstage.api.receiver.AddonCommand;
import com.nachtraben.soundstage.api.receiver.ListenerMute;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.ReceiverListener;
import com.nachtraben.soundstage.api.receiver.StartGate;
import com.nachtraben.soundstage.api.receiver.StartRequest;
import com.nachtraben.soundstage.api.receiver.Verdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

// What add-ons registered to follow and steer receivers. Gates and mutes are asked in place; events wait in one
// queue that the server thread drains at the end of each tick, in order.
public final class ReceiverHooks {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // Events held while the server is busy; past this a stalled server drops new events rather than fill its memory.
    // Tasks given to later (a broadcast's start, a reply) are not counted, so a promise made to an add-on is kept.
    static final int MAX_PENDING_EVENTS = 65_536;
    private static final Set<String> RESERVED_COMMANDS = Set.of("oauth", "status", "reload");

    public record Hook<T>(String addonId, T hook) {
    }

    private static final List<Hook<ReceiverListener>> LISTENERS = new CopyOnWriteArrayList<>();
    private static final List<Hook<StartGate>> START_GATES = new CopyOnWriteArrayList<>();
    private static final List<Hook<ActionGate>> ACTION_GATES = new CopyOnWriteArrayList<>();
    private static final List<Hook<ListenerMute>> MUTES = new CopyOnWriteArrayList<>();
    private static final Map<String, Hook<AddonCommand>> COMMANDS = new LinkedHashMap<>();
    private static final Queue<Runnable> EVENTS = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING = new AtomicInteger();

    private ReceiverHooks() {
    }

    static void listener(String addonId, ReceiverListener listener) {
        LISTENERS.add(new Hook<>(addonId, listener));
    }

    static void startGate(String addonId, StartGate gate) {
        START_GATES.add(new Hook<>(addonId, gate));
    }

    static void actionGate(String addonId, ActionGate gate) {
        ACTION_GATES.add(new Hook<>(addonId, gate));
    }

    static void mute(String addonId, ListenerMute mute) {
        MUTES.add(new Hook<>(addonId, mute));
    }

    // A name that is malformed, Soundstage's own or already taken is refused with one log line.
    static synchronized boolean command(String addonId, AddonCommand command) {
        String name = command.name().toLowerCase(Locale.ROOT);
        if (!AddonCommand.validName(command.name()) || RESERVED_COMMANDS.contains(name)
                || COMMANDS.containsKey(name)) {
            LOGGER.warn("Add-on {} asked for the command /soundstage {}, which is taken or not a valid name; it is "
                    + "left out", addonId, command.name());
            return false;
        }
        COMMANDS.put(name, new Hook<>(addonId, command));
        return true;
    }

    public static synchronized List<Hook<AddonCommand>> commands() {
        return List.copyOf(COMMANDS.values());
    }

    public static boolean hasListeners() {
        return !LISTENERS.isEmpty();
    }

    public static boolean hasStartGates() {
        return !START_GATES.isEmpty();
    }

    public static boolean hasActionGates() {
        return !ACTION_GATES.isEmpty();
    }

    public static boolean hasMutes() {
        return !MUTES.isEmpty();
    }

    // The first refusal of the gates in the order they were registered; a gate that throws or answers null allows.
    public static Verdict start(StartRequest request) {
        for (Hook<StartGate> gate : START_GATES) {
            Verdict verdict = refusal(gate.addonId(), "start gate", () -> gate.hook().check(request));
            if (verdict != null) return verdict;
        }
        return Verdict.allow();
    }

    public static Verdict action(ActionRequest request) {
        for (Hook<ActionGate> gate : ACTION_GATES) {
            Verdict verdict = refusal(gate.addonId(), "action gate", () -> gate.hook().check(request));
            if (verdict != null) return verdict;
        }
        return Verdict.allow();
    }

    private static Verdict refusal(String addonId, String kind, Supplier<Verdict> ask) {
        try {
            Verdict verdict = ask.get();
            return verdict != null && !verdict.allowed() ? verdict : null;
        } catch (Throwable t) {
            Addons.warn(addonId, kind, t.toString());
            return null;
        }
    }

    public static boolean muted(ReceiverKey receiver, UUID player) {
        for (Hook<ListenerMute> mute : MUTES) {
            try {
                if (mute.hook().muted(receiver, player)) return true;
            } catch (Throwable t) {
                Addons.warn(mute.addonId(), "listener mute", t.toString());
            }
        }
        return false;
    }

    // Takes out the players an add-on mutes for a receiver, who get none of its sound and none of its displays'
    // pictures; the key is read only when an add-on mutes anyone.
    public static <P> void dropMuted(Supplier<ReceiverKey> receiver, Collection<P> players, Function<P, UUID> id) {
        if (MUTES.isEmpty() || players.isEmpty()) return;
        ReceiverKey key = receiver.get();
        players.removeIf(player -> muted(key, id.apply(player)));
    }

    // One event for every listener, run by the next drain; call is given each listener in turn.
    public static void post(String kind, Consumer<ReceiverListener> call) {
        if (LISTENERS.isEmpty()) return;
        if (PENDING.incrementAndGet() > MAX_PENDING_EVENTS) {
            PENDING.decrementAndGet();
            return;
        }
        EVENTS.add(() -> {
            PENDING.decrementAndGet();
            for (Hook<ReceiverListener> listener : LISTENERS) {
                try {
                    call.accept(listener.hook());
                } catch (Throwable t) {
                    Addons.warn(listener.addonId(), "receiver " + kind, t.toString());
                }
            }
        });
    }

    // A task for the server thread after the current change is done, in order with the events.
    public static void later(Runnable task) {
        EVENTS.add(task);
    }

    // On the server thread at the end of each tick; what a task posts runs in this drain too, after it.
    public static void drain() {
        Runnable task;
        int limit = MAX_PENDING_EVENTS;
        while (limit-- > 0 && (task = EVENTS.poll()) != null) {
            try {
                task.run();
            } catch (Throwable t) {
                LOGGER.warn("A receiver event failed: {}", t.toString());
            }
        }
    }

    public static void forgetEvents() {
        EVENTS.clear();
        PENDING.set(0);
    }
}
