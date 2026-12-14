package com.nachtraben.soundstage.core.lifetime;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import dev.armadeus.armalib.core.thread.DaemonThreads;

// An executor its lifetime owns: made on first use, shut down when the lifetime's run ends and made again when next
// used. Work already given to it finishes; nothing waits for it to.
public final class LifetimeExecutor<E extends ExecutorService> implements Executor {
    private final String name;
    private final Function<String, E> make;
    private volatile E current;

    LifetimeExecutor(String name, Function<String, E> make) {
        this.name = name;
        this.make = make;
    }

    // One daemon thread for delayed tasks. A delayed task still waiting when the run ends is dropped, and the thread
    // of a task given after that ends once idle, so none outlives the next world's start.
    public static ScheduledExecutorService scheduled(String name) {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, DaemonThreads.factory(name));
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        executor.setKeepAliveTime(30, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    public String name() {
        return name;
    }

    public E get() {
        E made = current;
        if (made != null) return made;
        synchronized (this) {
            if (current == null) current = make.apply(name);
            return current;
        }
    }

    // A task given just as the run ends goes to the next executor; the executor's own refusal (a full queue) stands.
    public <T> T use(Function<? super E, T> call) {
        E executor = get();
        try {
            return call.apply(executor);
        } catch (RejectedExecutionException e) {
            if (!executor.isShutdown()) throw e;
            return call.apply(get());
        }
    }

    @Override
    public void execute(Runnable task) {
        use(executor -> {
            executor.execute(task);
            return null;
        });
    }

    public boolean made() {
        return current != null;
    }

    synchronized void close() {
        E closing = current;
        current = null;
        if (closing != null) closing.shutdown();
    }
}
