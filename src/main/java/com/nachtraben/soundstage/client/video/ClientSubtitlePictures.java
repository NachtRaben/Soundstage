package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.ClientLifetimes;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.video.PictureExpander;
import com.nachtraben.soundstage.core.video.PictureWire;
import com.nachtraben.soundstage.core.video.VideoMemoryBudget;
import com.nachtraben.soundstage.network.SubtitlePicturePacket;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// Picture subtitles on this game. The handler only keeps each cue as sent, by bytes; a worker makes the picture due
// now and the next; the render thread only uploads a finished one, never waiting for one that is late.
public final class ClientSubtitlePictures {
    static final long RECEIVER_BYTES = 4L * 1024 * 1024;
    static final long ALL_BYTES = 32L * 1024 * 1024;
    static final int MAX_CUES = 500;
    static final long TEXTURE_BYTES = 64L * 1024 * 1024;
    static final long UPLOAD_BYTES_PER_FRAME = 8L * 1024 * 1024;
    private static final long IDLE_NANOS = 10_000_000_000L;
    private static final long SWEEP_NANOS = 1_000_000_000L;

    private static final VideoMemoryBudget TEXTURES = new VideoMemoryBudget(TEXTURE_BYTES);
    private static final Map<BlockPos, Receiver> receivers = new HashMap<>();
    private static final LifetimeExecutor<ThreadPoolExecutor> WORKER = ClientLifetimes.WORLD.executor(
            "Soundstage-Subtitle-Pictures", ClientSubtitlePictures::worker);
    private static long held;
    private static long uploadFrame = -1;
    private static long uploadedBytes;
    private static long lastSweep;
    private static int nextTexture;

    // What a display draws: the texture, and the cue whose parts and canvas place it.
    public record Shown(ResourceLocation texture, PictureWire wire) {}

    private record Made(int generation, PictureWire wire, ByteBuffer rgba) {}

    private ClientSubtitlePictures() {}

    private static ThreadPoolExecutor worker(String name) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(16),
                DaemonThreads.factory(name));
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static final class Receiver {
        final BlockPos pos;
        volatile int generation = Integer.MIN_VALUE;
        final List<PictureWire> cues = new ArrayList<>();
        long bytes;
        final Map<PictureWire, Made> made = new ConcurrentHashMap<>();
        final Map<PictureWire, Boolean> asked = new HashMap<>();
        PictureWire active;
        PictureWire next;
        // The worker's own: the last picture it inflated, which a fade's palette is applied to again.
        PictureWire inflatedFor;
        byte[] inflated;
        @Nullable VideoTexture texture;
        @Nullable ResourceLocation textureId;
        final VideoMemoryBudget.Share memory = ClientVideoReceivers.MEMORY.share();
        final VideoMemoryBudget.Share textures = TEXTURES.share();
        @Nullable PictureWire onTexture;
        @Nullable PictureWire uploading;
        int uploadedRows;
        @Nullable Shown shown;
        @Nullable Shown frameShown;
        long frame = -1;
        boolean frameInView;
        long lastAsked;
        long lastMillis = Long.MIN_VALUE;

        Receiver(BlockPos pos) {
            this.pos = pos;
        }
    }

    public static void handle(SubtitlePicturePacket packet) {
        if (Minecraft.getInstance().level == null) return;
        Receiver receiver = receivers.computeIfAbsent(packet.receiverPos, Receiver::new);
        if (receiver.lastAsked == 0) receiver.lastAsked = System.nanoTime();
        if (packet.generation != receiver.generation) {
            forgetCues(receiver);
            releaseTexture(receiver);
            receiver.generation = packet.generation;
        }
        PictureWire wire = packet.wire;
        long size = wire.bytes();
        // Room is made from cues that have ended; one still due is kept and the newcomer refused instead.
        Iterator<PictureWire> held = receiver.cues.iterator();
        while ((receiver.bytes + size > RECEIVER_BYTES || ClientSubtitlePictures.held + size > ALL_BYTES
                || receiver.cues.size() >= MAX_CUES) && held.hasNext()) {
            PictureWire old = held.next();
            if (old.endMs() > receiver.lastMillis || old == receiver.onTexture) break;
            held.remove();
            drop(receiver, old);
        }
        if (ClientSubtitlePictures.held + size > ALL_BYTES) dropIdleOthers(receiver, System.nanoTime());
        if (receiver.bytes + size > RECEIVER_BYTES || ClientSubtitlePictures.held + size > ALL_BYTES
                || receiver.cues.size() >= MAX_CUES) {
            return;
        }
        int at = receiver.cues.size();
        while (at > 0 && receiver.cues.get(at - 1).startMs() > wire.startMs()) at--;
        receiver.cues.add(at, wire);
        receiver.bytes += size;
        ClientSubtitlePictures.held += size;
    }

    // A reset from the server: this viewer's track changed, so what was held and shown goes.
    public static void reset(BlockPos pos, int generation) {
        Receiver receiver = receivers.get(pos);
        if (receiver == null) return;
        forgetCues(receiver);
        if (receiver.generation != generation) releaseTexture(receiver);
        receiver.generation = generation;
    }

    public static void stop(BlockPos pos) {
        Receiver receiver = receivers.remove(pos);
        if (receiver == null) return;
        forgetCues(receiver);
        releaseTexture(receiver);
    }

    public static void clear() {
        for (Receiver receiver : receivers.values()) {
            forgetCues(receiver);
            releaseTexture(receiver);
        }
        receivers.clear();
        held = 0;
    }

    // Render thread, every screen block of a display: the picture due at the film's time, once its texture holds it.
    // A receiver's displays may face every way, and a shadow pass draws first, so any display in view does the work.
    public static @Nullable Shown shown(BlockPos pos, long trackMillis, boolean inView) {
        Receiver receiver = receivers.get(pos);
        if (receiver == null) return null;
        long frame = ClientAudioReceiver.renderFrame();
        if (receiver.frame == frame && (receiver.frameInView || !inView)) return receiver.frameShown;
        receiver.frame = frame;
        receiver.frameInView = inView;
        long nowNanos = System.nanoTime();
        receiver.lastAsked = nowNanos;
        receiver.lastMillis = trackMillis;
        if (nowNanos - lastSweep > SWEEP_NANOS) sweep(nowNanos);
        PictureWire active = null, next = null;
        for (PictureWire wire : receiver.cues) {
            if (wire.startMs() <= trackMillis) {
                if (wire.endMs() > trackMillis) active = wire;
            } else {
                next = wire;
                break;
            }
        }
        if (active != receiver.active || next != receiver.next) {
            receiver.active = active;
            receiver.next = next;
            receiver.made.keySet().removeIf(wire -> wire != receiver.active && wire != receiver.next);
            receiver.asked.keySet().removeIf(wire -> wire != receiver.active && wire != receiver.next);
        }
        if (inView) {
            ask(receiver, active);
            ask(receiver, next);
        }
        if (active != null && active != receiver.onTexture && inView) upload(receiver, active, frame);
        receiver.frameShown = active != null && active == receiver.onTexture ? receiver.shown : null;
        return receiver.frameShown;
    }

    private static void ask(Receiver receiver, @Nullable PictureWire wire) {
        if (wire == null || receiver.asked.containsKey(wire) || wire == receiver.onTexture) return;
        PictureWire base = wire.paletteOnly() ? base(receiver, wire) : wire;
        if (base == null) return;
        int generation = receiver.generation;
        try {
            WORKER.execute(() -> make(receiver, generation, wire, base));
            receiver.asked.put(wire, Boolean.TRUE);
        } catch (RejectedExecutionException full) {
            receiver.asked.remove(wire);
        }
    }

    private static @Nullable PictureWire base(Receiver receiver, PictureWire fade) {
        for (PictureWire wire : receiver.cues) {
            if (wire.startMs() == fade.pixelsFrom() && !wire.paletteOnly()
                    && Arrays.equals(wire.boxes(), fade.boxes())) {
                return wire;
            }
        }
        return null;
    }

    // Worker: a fade reuses the indexes of the picture it names, so only its palette is applied again.
    private static void make(Receiver receiver, int generation, PictureWire wire, PictureWire base) {
        if (receiver.generation != generation) return;
        byte[] indexes = receiver.inflatedFor == base ? receiver.inflated : base.inflate();
        if (indexes == null) return;
        receiver.inflatedFor = base;
        receiver.inflated = indexes;
        ByteBuffer rgba = ByteBuffer.allocateDirect(PictureExpander.rgbaBytes(base));
        if (!PictureExpander.expand(base, indexes, wire.palette(), rgba)) return;
        rgba.flip();
        if (receiver.generation == generation) receiver.made.put(wire, new Made(generation, wire, rgba));
    }

    private static void upload(Receiver receiver, PictureWire active, long frame) {
        Made made = receiver.made.get(active);
        if (made == null || made.generation != receiver.generation) return;
        if (uploadFrame != frame) {
            uploadFrame = frame;
            uploadedBytes = 0;
        }
        int width = active.atlasWidth(), height = active.atlasHeight();
        int rowBytes = width * 4;
        if (UPLOAD_BYTES_PER_FRAME - uploadedBytes < rowBytes) return;
        if (receiver.uploading != active && !startUpload(receiver, width, height)) return;
        receiver.uploading = active;
        // A large picture goes up in bands over several frames; it is shown once the last band is in.
        int rows = (int) Math.min(height - receiver.uploadedRows, (UPLOAD_BYTES_PER_FRAME - uploadedBytes) / rowBytes);
        ByteBuffer band = made.rgba().slice(receiver.uploadedRows * rowBytes, rows * rowBytes);
        receiver.texture.write(band, 0, receiver.uploadedRows, width, rows);
        receiver.uploadedRows += rows;
        uploadedBytes += (long) rows * rowBytes;
        if (receiver.uploadedRows < height) return;
        receiver.texture.fillMipmaps();
        receiver.uploading = null;
        receiver.made.remove(active);
        receiver.onTexture = active;
        receiver.shown = new Shown(receiver.textureId, active);
    }

    // The texture is sized for a new picture, so it no longer holds the one shown before.
    private static boolean startUpload(Receiver receiver, int width, int height) {
        long bytes = (long) width * height * 4;
        long levels = bytes + bytes / 3;
        long before = receiver.textures.held();
        if (!receiver.textures.hold(levels)) return false;
        if (!receiver.memory.hold(levels)) {
            receiver.textures.hold(before);
            return false;
        }
        if (receiver.texture == null) {
            receiver.texture = VideoTexture.subtitle();
            receiver.textureId = ResourceLocation.fromNamespaceAndPath("soundstage",
                    "subtitle_picture/" + nextTexture++);
            Minecraft.getInstance().getTextureManager().register(receiver.textureId, receiver.texture);
        }
        receiver.texture.allocate(width, height);
        receiver.onTexture = null;
        receiver.shown = null;
        receiver.uploadedRows = 0;
        return true;
    }

    // The shared room is full: receivers no display has asked for lately, left mid-film, give theirs up first.
    private static void dropIdleOthers(Receiver keep, long nowNanos) {
        Iterator<Receiver> it = receivers.values().iterator();
        while (it.hasNext()) {
            Receiver other = it.next();
            if (other == keep || nowNanos - other.lastAsked <= IDLE_NANOS) continue;
            it.remove();
            forgetCues(other);
            releaseTexture(other);
        }
    }

    private static void sweep(long nowNanos) {
        lastSweep = nowNanos;
        for (Receiver receiver : receivers.values()) {
            if (receiver.texture != null && nowNanos - receiver.lastAsked > IDLE_NANOS) releaseTexture(receiver);
        }
    }

    private static void drop(Receiver receiver, PictureWire wire) {
        receiver.bytes -= wire.bytes();
        held -= wire.bytes();
        receiver.made.remove(wire);
        receiver.asked.remove(wire);
    }

    private static void forgetCues(Receiver receiver) {
        held -= receiver.bytes;
        receiver.bytes = 0;
        receiver.cues.clear();
        receiver.made.clear();
        receiver.asked.clear();
        receiver.active = null;
        receiver.next = null;
        receiver.onTexture = null;
        receiver.uploading = null;
        receiver.shown = null;
        receiver.frameShown = null;
        receiver.frame = -1;
    }

    private static void releaseTexture(Receiver receiver) {
        receiver.onTexture = null;
        receiver.uploading = null;
        receiver.shown = null;
        receiver.frameShown = null;
        receiver.frame = -1;
        receiver.memory.release();
        receiver.textures.release();
        if (receiver.texture == null) return;
        VideoTexture.unregister(receiver.textureId, receiver.texture);
        receiver.texture = null;
        receiver.textureId = null;
    }
}
