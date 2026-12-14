package com.nachtraben.soundstage.client.video;

import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.core.PlayState;
import com.nachtraben.soundstage.core.video.DecoderChoices;
import com.nachtraben.soundstage.core.video.DisplayWait;
import com.nachtraben.soundstage.core.video.MemoryWaits;
import com.nachtraben.soundstage.core.video.SlowStops;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.VideoMemoryBudget;
import com.nachtraben.soundstage.network.VideoNoticeS2CPacket;
import com.nachtraben.soundstage.network.VideoPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public final class ClientVideoReceivers {

    private ClientVideoReceivers() {}

    public record Frame(ResourceLocation texture, int width, int height, long ptsMillis) {}

    static final long IDLE_RELEASE_NANOS = 30_000_000_000L;

    static final int MAX_RECEIVERS = 32;

    static final VideoMemoryBudget MEMORY = new VideoMemoryBudget(VideoMemoryBudget.CLIENT_BYTES);

    private static final Map<BlockPos, ClientVideoReceiver> receivers = new HashMap<>();
    private static final MemoryWaits<ClientVideoReceiver> MEMORY_WAITS = new MemoryWaits<>();
    private static boolean refusalReported;
    static final SlowStops<BlockPos> SLOW_STOPS = new SlowStops<>();

    public static void handle(VideoPacket packet) {
        if (Minecraft.getInstance().level == null) return;
        long now = System.nanoTime();
        ClientVideoReceiver receiver = receivers.get(packet.receiverPos);
        if (receiver == null) {
            if (packet.kind == VideoPacket.Kind.STOP) {
                ClientSubtitlePictures.stop(packet.receiverPos);
                return;
            }
            if (receivers.size() >= MAX_RECEIVERS) {
                if (!refusalReported) {
                    refusalReported = true;
                    LoggerFactory.getLogger("Soundstage").warn(
                            "video from more than {} receivers at once; the rest are not shown",
                            MAX_RECEIVERS);
                }
                return;
            }
            receiver = new ClientVideoReceiver(packet.receiverPos);
            receivers.put(receiver.pos, receiver);
        }
        switch (packet.kind) {
            case START -> receiver.start(packet.generation, now, packet.stream(), packet.width, packet.height);
            case FRAME -> {
                if (packet.fragmentTotal() == 0) {
                    receiver.frame(packet.generation, packet.millis, packet.flag, packet.data, now);
                } else {
                    receiver.fragment(packet.generation, packet.millis, packet.flag, packet.fragmentTotal(),
                            packet.fragmentOffset(), packet.data, now);
                }
            }
            case CLOCK -> receiver.heartbeat(packet.generation, packet.millis, packet.flag, now);
            case STOP -> {
                receiver.stop(packet.generation, now);
                ClientSubtitlePictures.stop(packet.receiverPos);
            }
        }
    }

    // `viewed` is whether this display is being watched (in view, from the front and not hidden).
    public static @Nullable Frame present(BlockPos receiverPos, boolean viewed, int cellsWide, int cellsHigh) {
        long renderFrame = ClientAudioReceiver.renderFrame();
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        if (receiver == null) return null;
        receiver.want(renderFrame, cellsWide, cellsHigh);
        return receiver.present(renderFrame, viewed);
    }

    // Main thread: the keeps of every other receiver end, for a watched one short of memory. True when one did.
    static boolean releaseKept(ClientVideoReceiver watched) {
        long now = System.nanoTime();
        boolean released = false;
        for (ClientVideoReceiver receiver : receivers.values()) {
            if (receiver != watched && receiver.yieldKeep(now)) released = true;
        }
        return released;
    }

    // Main thread: a receiver refused video memory waits in line, keeping its place if it already does.
    static void waitForMemory(ClientVideoReceiver receiver) {
        MEMORY_WAITS.add(receiver);
    }

    // Main thread, once a tick and before any picture reserves memory: room given back goes to the waiting receivers.
    static void offerRoom(long nowNanos) {
        MEMORY_WAITS.offer(receiver -> receiver.wake(nowNanos));
    }

    // Whether a receiver is known to send no picture, so no display of it needs judging.
    public static boolean noPictureComing(BlockPos receiverPos) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        return info != null && !info.pictureExpected();
    }

    public static void networkNotice(BlockPos receiverPos, VideoNoticeS2CPacket.Notice notice) {
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        if (receiver != null) receiver.networkNotice(notice);
    }

    public static boolean needsSetup(BlockPos receiverPos) {
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        return receiver != null && receiver.needsSetup();
    }

    // The decoder that made this receiver's last picture, by the media module's name for it, or "".
    public static String decoderName(BlockPos receiverPos) {
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        return receiver == null ? ""
                : VideoBackends.decoderTitle(DecoderChoices.named(receiver.needsSetup(), receiver.decoderName()));
    }

    // What the card says about the picture: this computer's own trouble first, else why the server sent none.
    public static String notice(BlockPos receiverPos) {
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        String own = receiver == null ? "" : receiver.notice();
        if (!own.isEmpty()) return own;
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        if (info == null || info.reason() == NoPictureReason.NONE) return "";
        return Component.translatable(info.reason().key()).getString();
    }

    // What a display of this receiver shows, by the one rule: the loading screen while anything waits. A display
    // not being watched waits for no picture, so it shows the card.
    public static DisplayWait.Shown shown(BlockPos receiverPos, boolean picture, boolean viewed) {
        boolean track = ClientDisplayInfo.get(receiverPos) != null;
        return DisplayWait.shown(track, playShown(receiverPos), picture, !picture && viewed && buffering(receiverPos));
    }

    // The server's play state as this client sees it: its sound stalled is waiting, a viewer out of reach is not.
    public static PlayState playShown(BlockPos receiverPos) {
        ClientAudioReceiver audio = AudioDecoder.getReceiver(receiverPos);
        boolean flowing = audio == null || audio.syncNanos() - audio.lastPacketNanos <= SOUND_STALL_NANOS;
        ClientDisplayInfo.Play play = ClientDisplayInfo.play(receiverPos);
        return PlayState.shown(play == null ? null : play.state(), flowing);
    }

    private static final long SOUND_STALL_NANOS = 500_000_000L;

    private static boolean buffering(BlockPos receiverPos) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        if (info == null) return false;
        long now = System.nanoTime();
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        return DisplayWait.buffering(info.pictureExpected(), now - info.receivedNanos(),
                receiver != null && receiver.running(),
                receiver == null ? Long.MAX_VALUE : now - receiver.pictureActivityNanos(),
                receiver != null && (receiver.waitingForMemory() || receiver.noticeKey() != null));
    }

    public static @Nullable Frame held(BlockPos receiverPos) {
        ClientDisplayInfo.Info info = ClientDisplayInfo.get(receiverPos);
        ClientVideoReceiver receiver = receivers.get(receiverPos);
        if (info == null || receiver == null) return null;
        return receiver.held(info.generation());
    }

    public static void tick() {
        VideoBackends.reportCapabilities();
        SubtitleLanguage.tick();
        long now = System.nanoTime();
        if (receivers.isEmpty()) return;
        offerRoom(now);
        Iterator<ClientVideoReceiver> it = receivers.values().iterator();
        while (it.hasNext()) {
            ClientVideoReceiver receiver = it.next();
            receiver.tick(now);
            if (receiver.quietNanos(now) > IDLE_RELEASE_NANOS) {
                it.remove();
                MEMORY_WAITS.remove(receiver);
                receiver.close();
            }
        }
    }

    static boolean stoppedTooSlow(BlockPos receiverPos) {
        return SLOW_STOPS.holds(receiverPos, VideoBackends.generation());
    }

    public static void clear() {
        for (ClientVideoReceiver receiver : receivers.values()) receiver.close();
        receivers.clear();
        MEMORY_WAITS.clear();
        SLOW_STOPS.clear();
        refusalReported = false;
        VideoBackends.forgetReported();
        SubtitleLanguage.clear();
    }
}
