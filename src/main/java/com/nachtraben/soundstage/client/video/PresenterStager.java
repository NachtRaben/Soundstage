package com.nachtraben.soundstage.client.video;

import com.mojang.blaze3d.systems.RenderSystem;
import com.nachtraben.soundstage.core.video.Wakeup;
import dev.armadeus.armalib.ui.StageRing;
import dev.armadeus.armalib.ui.StreamingTexture;
import dev.armadeus.armalib.ui.TextureStages;
import dev.armadeus.armaweave.gpu.StagedFrame;
import dev.armadeus.armaweave.host.VideoFrame;
import dev.armadeus.armaweave.host.VideoStager;
import net.minecraft.client.Minecraft;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

// One receiver's stage buffers, handed to its presenter. A picture that finds no buffer ready waits on the presenter's
// thread for the render thread to make one, so the render thread never copies a picture itself.
final class PresenterStager {
    static final long WAIT_NANOS = 250_000_000L;

    private final StageRing.Budget budget;
    private final Wakeup made = new Wakeup();
    private volatile StageRing<StreamingTexture> ring;
    // Let go but not yet closed: closing waits for a presenter thread still copying, so it runs outside the lock.
    private final Queue<StageRing<StreamingTexture>> released = new ConcurrentLinkedQueue<>();
    private volatile boolean closed;
    // Moves on at each release: a presenter staging through an older view makes no ring after it was let go.
    private volatile int epoch;

    PresenterStager(StageRing.Budget budget) {
        this.budget = budget;
    }

    // Told as each picture leaves staging, staged or not: its time, and how long it waited for the render thread.
    interface Ready {
        void picture(long ptsNanos, long waitedNanos);
    }

    // The stager one presenter is handed; it stages nothing once the receiver released that presenter's buffers.
    VideoStager forPresenter(Ready ready) {
        int view = epoch;
        return (frame, release) -> stage(frame, release, view, ready);
    }

    StagedFrame stage(VideoFrame frame, Runnable release, int view, Ready ready) {
        StageRing<StreamingTexture> r = ring(view);
        StagedFrame staged = null;
        long waited = 0;
        long deadline = System.nanoTime() + WAIT_NANOS;
        while (r != null) {
            long mark = made.mark();
            int at = r.made();
            long from = System.nanoTime();
            staged = r.stage(frame, release);
            if (staged != null) {
                VideoBackends.METRICS.copied(System.nanoTime() - from);
                break;
            }
            long left = deadline - System.nanoTime();
            if (left <= 0 || closed || epoch != view || ring != r || r.refused()) break;
            long waitFrom = System.nanoTime();
            try {
                if (r.made() == at) made.await(mark, Math.max(1, left / 1_000_000L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            waited += System.nanoTime() - waitFrom;
        }
        ready.picture(frame.ptsNanos(), waited);
        return staged;
    }

    private synchronized StageRing<StreamingTexture> ring(int view) {
        if (closed || epoch != view) return null;
        if (ring == null) ring = TextureStages.create("soundstage video stages", budget);
        return ring;
    }

    // Render thread, once a frame: buffers whose copies passed are free again and more are made writable.
    void service() {
        closeReleased();
        StageRing<StreamingTexture> r = ring;
        if (r == null) return;
        int before = r.made();
        r.frame();
        if (r.made() != before || r.refused()) made.signal();
    }

    StageRing<StreamingTexture> current() {
        return ring;
    }

    // Any thread: the buffers go back on the render thread, after a presenter thread still copying into one. On the
    // render thread the caller holds the receiver's lock, so they go at its closeReleased once the lock is let go.
    synchronized void release() {
        StageRing<StreamingTexture> r = ring;
        ring = null;
        epoch++;
        made.signal();
        if (r == null) return;
        released.add(r);
        if (!RenderSystem.isOnRenderThread()) closeReleased();
    }

    // Any thread holding no lock of the receiver's: what was let go closes on the render thread, after a copy still
    // running into it.
    void closeReleased() {
        if (released.isEmpty()) return;
        if (!RenderSystem.isOnRenderThread()) {
            onRenderThread(this::closeReleased);
            return;
        }
        for (StageRing<StreamingTexture> r = released.poll(); r != null; r = released.poll()) r.close();
    }

    synchronized void close() {
        closed = true;
        release();
    }

    static void onRenderThread(Runnable task) {
        if (RenderSystem.isOnRenderThread()) task.run();
        //? if >=1.21.11 {
        /*else Minecraft.getInstance().execute(task);
        *///?} else {
        else RenderSystem.recordRenderCall(task::run);
        //?}
    }
}
