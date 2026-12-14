package com.nachtraben.soundstage.core.lifetime;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;

// One kind of run (a server, a world, a sound engine): the steps each of its phases runs, in the order they were added,
// and the executors it owns, which close once its last phase has run so the next run gets fresh threads.
public final class Lifetime<P extends Enum<P>, C> {
    private final String name;
    private final P last;
    private final Map<P, List<Step<C>>> steps;
    private final List<LifetimeExecutor<?>> executors = new ArrayList<>();

    private record Step<T>(String holder, Consumer<? super T> action) {}

    public Lifetime(String name, Class<P> phases) {
        P[] all = phases.getEnumConstants();
        if (all.length == 0) throw new IllegalArgumentException(name + " has no phases");
        this.name = name;
        this.last = all[all.length - 1];
        this.steps = new EnumMap<>(phases);
        for (P phase : all) steps.put(phase, new ArrayList<>());
    }

    public synchronized Lifetime<P, C> on(P phase, String holder, Consumer<? super C> action) {
        steps.get(phase).add(new Step<>(holder, action));
        return this;
    }

    public synchronized <E extends ExecutorService> LifetimeExecutor<E> executor(String threadName,
            Function<String, E> make) {
        LifetimeExecutor<E> owned = new LifetimeExecutor<>(threadName, make);
        executors.add(owned);
        return owned;
    }

    // Every step runs even when one before it fails; the first failure is thrown once the rest have run.
    public void run(P phase, C context) {
        List<Step<C>> due;
        List<LifetimeExecutor<?>> closing;
        synchronized (this) {
            due = List.copyOf(steps.get(phase));
            closing = phase == last ? List.copyOf(executors) : List.of();
        }
        Failed failed = null;
        for (Step<C> step : due) {
            try {
                step.action().accept(context);
            } catch (RuntimeException | LinkageError e) {
                String what = name + " " + phase.name().toLowerCase(Locale.ROOT) + ": " + step.holder() + " failed";
                if (failed == null) failed = new Failed(what, e);
                else failed.addSuppressed(new Failed(what, e));
            }
        }
        for (LifetimeExecutor<?> executor : closing) executor.close();
        if (failed != null) throw failed;
    }

    public synchronized List<String> holders(P phase) {
        List<String> out = new ArrayList<>();
        for (Step<C> step : steps.get(phase)) out.add(step.holder());
        return out;
    }

    public synchronized List<String> executors() {
        List<String> out = new ArrayList<>();
        for (LifetimeExecutor<?> executor : executors) out.add(executor.name());
        return out;
    }

    public static final class Failed extends RuntimeException {
        Failed(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
