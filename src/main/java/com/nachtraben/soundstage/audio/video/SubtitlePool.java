package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.video.SubtitleBudget;
import com.nachtraben.soundstage.Lifetimes;
import dev.armadeus.armalib.core.thread.DaemonThreads;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class SubtitlePool {

    // Each reader follows its film while it plays and mostly sleeps; one waiting in the queue would show nothing.
    public static final int THREADS = 32;
    static final int QUEUED = 32;

    public static final LifetimeExecutor<ThreadPoolExecutor> EXECUTOR = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Subtitles", SubtitlePool::pool);

    public static final SubtitleBudget BUDGET = new SubtitleBudget(SubtitleBudget.SERVER_BYTES);

    private SubtitlePool() {
    }

    private static ThreadPoolExecutor pool(String name) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUED), DaemonThreads.named(name));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
