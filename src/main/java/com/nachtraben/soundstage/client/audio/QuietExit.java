package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.ExitGate;
import dev.armadeus.armalib.media.ArmaMedia;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public final class QuietExit {

    private static final ExitGate GATE = new ExitGate(ArmaMedia::isShutDown);
    private static final long SILENCE_WAIT_MILLIS = 500;

    private static volatile Executor soundThread;

    private QuietExit() {}

    public static boolean closing() {
        return !GATE.admits();
    }

    public static boolean unlessClosing(Runnable action) {
        return GATE.runIfAdmitted(action);
    }

    public static void joined() {
        GATE.open();
    }

    public static void useSoundThread(Executor executor) {
        soundThread = executor;
    }

    public static void begin() {
        GATE.close();
        List<StreamingSoundInstance> streams = new ArrayList<>();
        for (ClientAudioReceiver receiver : AudioDecoder.receivers()) {
            synchronized (receiver) {
                streams.addAll(receiver.streams.values());
            }
        }
        silence(streams);
        Minecraft minecraft = Minecraft.getInstance();
        for (StreamingSoundInstance stream : streams) minecraft.getSoundManager().stop(stream);
        AudioDecoder.clear();
    }

    // On the sound thread, which may be pumping these sources, and ahead of the stops it then runs; waited for, so
    // nothing plays on once leaving begins.
    private static void silence(List<StreamingSoundInstance> streams) {
        Executor sound = soundThread;
        if (streams.isEmpty() || sound == null) return;
        try {
            CompletableFuture.runAsync(() -> {
                for (StreamingSoundInstance stream : streams) {
                    JitterAudioStream jitter = stream.getJitterStream();
                    if (jitter != null) jitter.silence();
                }
            }, sound).get(SILENCE_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LoggerFactory.getLogger("Soundstage").warn("the speakers were not silenced in time on leaving",
                    e);
        }
    }
}
