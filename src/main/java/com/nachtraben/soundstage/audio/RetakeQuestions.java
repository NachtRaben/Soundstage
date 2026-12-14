package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.video.VideoCapableTrack;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.Lifetimes;
import com.nachtraben.soundstage.util.ServerTasks;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

// Asks a playing track, about once a second, whether its picture or surround needs the track started again, and hands
// a yes to the server thread. Each player that plays a track with a picture keeps one.
final class RetakeQuestions {
    // The question takes locks the pictures share; on a throttled server their holders stall, so it is asked off the
    // sound's thread, one question at a time for each player.
    private static final LifetimeExecutor<ExecutorService> QUESTIONS = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Picture-Questions", name -> Executors.newSingleThreadExecutor(DaemonThreads.named(name)));

    interface Answer {
        void retake(AudioTrack track, boolean surround, VideoCapableTrack.PictureRetake picture);
    }

    private final AtomicBoolean asking = new AtomicBoolean();
    private volatile long nextRetakeLookNanos;
    private volatile long nextCheckLookNanos;

    void look(@Nullable AudioTrack track, @Nullable MinecraftServer server, Answer answer) {
        long now = System.nanoTime();
        if (!(track instanceof VideoCapableTrack video)) return;
        // A run waiting for the encoder check needs no back-off: it starts again the moment the check is done.
        boolean checkWait = video.awaitsEncoderCheck() && now >= nextCheckLookNanos;
        if (now < nextRetakeLookNanos && !checkWait) return;
        if (!asking.compareAndSet(false, true)) return;
        nextCheckLookNanos = now + 1_000_000_000L;
        nextRetakeLookNanos = now + 1_000_000_000L;
        try {
            QUESTIONS.execute(() -> {
                try {
                    ask(track, video, server, answer);
                } finally {
                    asking.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            asking.set(false);
        }
    }

    private void ask(AudioTrack track, VideoCapableTrack video, @Nullable MinecraftServer server, Answer answer) {
        boolean surround = video.surroundPending();
        VideoCapableTrack.PictureRetake picture = video.pictureRetake();
        if (!surround && picture == VideoCapableTrack.PictureRetake.NONE) return;
        nextRetakeLookNanos = System.nanoTime() + 5_000_000_000L;
        if (server == null) return;
        ServerTasks.post(server, () -> answer.retake(track, surround, picture));
    }
}
