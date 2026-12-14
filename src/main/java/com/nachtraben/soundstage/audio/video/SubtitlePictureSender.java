package com.nachtraben.soundstage.audio.video;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.video.PictureWire;
import com.nachtraben.soundstage.core.video.PictureWires;
import com.nachtraben.soundstage.core.video.SubtitleAllowance;
import com.nachtraben.soundstage.core.video.SubtitleCue;
import com.nachtraben.soundstage.core.video.SubtitleViewers;
import com.nachtraben.soundstage.Lifetimes;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// Picture subtitles on their way to one relay's viewers: only to those sent the picture, within each viewer's own
// allowance and the relay's turn, through the gate the picture's frames pass.
final class SubtitlePictureSender {
    static final SubtitleAllowance<UUID> ALLOWANCE = new SubtitleAllowance<>();
    static final long TURN_BYTES = 512 * 1024;
    private static final LifetimeExecutor<ThreadPoolExecutor> PACKER = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Subtitle-Pictures", SubtitlePictureSender::packer);
    private static final PictureWires WIRES = new PictureWires(PACKER, PictureWires.SERVER_BYTES);

    interface Gate {
        boolean send(ServerPlayer viewer, int bytes, long nowNanos);
    }

    private final List<PictureWire> taken = new ArrayList<>();
    private long turnBytes;

    private static ThreadPoolExecutor packer(String name) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(PictureWires.MAX_PACKING * 2), DaemonThreads.factory(name));
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    static void forget(UUID player) {
        ALLOWANCE.forget(player);
    }

    static long refused() {
        return WIRES.refused();
    }

    void newTurn() {
        turnBytes = 0;
    }

    // What one step took for this viewer, in order; read and cleared before the next viewer's step.
    List<PictureWire> taken() {
        return taken;
    }

    SubtitleViewers.Take take(ServerPlayer player, boolean watching, SubtitleCue cue, Gate gate, long nowNanos) {
        if (!watching) return SubtitleViewers.Take.WAIT;
        switch (WIRES.state(cue)) {
            case PACKING -> {
                return SubtitleViewers.Take.WAIT;
            }
            case REFUSED -> {
                return SubtitleViewers.Take.SKIP;
            }
            case READY -> {
            }
        }
        PictureWire wire = WIRES.wire(cue);
        if (wire == null) return SubtitleViewers.Take.WAIT;
        int bytes = wire.bytes();
        UUID id = player.getUUID();
        if (turnBytes + bytes > TURN_BYTES || !ALLOWANCE.affords(id, bytes, nowNanos)) return SubtitleViewers.Take.WAIT;
        if (!gate.send(player, bytes, nowNanos)) return SubtitleViewers.Take.WAIT;
        ALLOWANCE.spend(id, bytes, nowNanos);
        turnBytes += bytes;
        taken.add(wire);
        return SubtitleViewers.Take.SEND;
    }
}
