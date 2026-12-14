package com.nachtraben.soundstage.client.audio;

import org.jetbrains.annotations.Nullable;
import com.nachtraben.soundstage.audio.WorldNight;
import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import com.nachtraben.soundstage.util.PlayerMessage;
import com.nachtraben.soundstage.block.PortableMiniBlockEntity;
import com.nachtraben.soundstage.block.ReceiverState;
import com.nachtraben.soundstage.registry.ModBlocks;
import com.nachtraben.soundstage.core.ReceiverRestart;
import com.nachtraben.soundstage.core.ReceiverContact;
import com.nachtraben.soundstage.audio.PortableAudio;
import com.nachtraben.soundstage.audio.SoundSupport;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.core.HearingLimit;
import com.nachtraben.soundstage.core.SilenceTally;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.SpeakerDispatch;
import com.nachtraben.soundstage.core.SpeakerHost;
import com.nachtraben.soundstage.core.SpeakerId;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.PlayedLevel;
import com.nachtraben.soundstage.core.link.DeliveryBound;
import com.nachtraben.soundstage.core.link.MemberBoxes;
import com.nachtraben.soundstage.network.AudioPacket;
import com.nachtraben.soundstage.network.ListenS2CPacket;
import com.nachtraben.soundstage.network.PortableCarrierS2CPacket;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import dev.armadeus.armalib.render.Cameras;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioDecoder {


    private static final Map<BlockPos, ClientAudioReceiver> receivers = new ConcurrentHashMap<>();
    // Bumped wherever the map above gains or loses a receiver, so the tick rebuilds its array only then.
    private static final AtomicInteger RECEIVERS_EDITED = new AtomicInteger();
    private static ClientAudioReceiver[] heldReceivers = new ClientAudioReceiver[0];
    private static int heldReceiversAt = -1;
    private static final VoicePlanner VOICES = new VoicePlanner();

    // Counted once it is in the map: counted inside computeIfAbsent, the planner could read the new count before the
    // receiver and never plan it.
    private static ClientAudioReceiver receiverFor(BlockPos pos) {
        ClientAudioReceiver held = receivers.get(pos);
        if (held != null) return held;
        ClientAudioReceiver made = receivers.computeIfAbsent(pos, at -> new ClientAudioReceiver(at,
                new OpusCodec.Decoder()));
        RECEIVERS_EDITED.incrementAndGet();
        return made;
    }

    private static boolean dropReceiver(BlockPos pos, ClientAudioReceiver receiver) {
        if (!receivers.remove(pos, receiver)) return false;
        RECEIVERS_EDITED.incrementAndGet();
        return true;
    }

    // The levels heard here, worked out only while something watches; each watcher says so once, on and off.
    public static void watchLevels(boolean on) {
        VOICES.watch(on);
        if (!on && !VOICES.watching()) {
            for (ClientAudioReceiver receiver : receivers.values()) receiver.dropLive();
        }
    }

    public static LevelsHere levelsHere() {
        return VOICES.here();
    }

    // The main thread: every heard receiver's speakers planned together, after this tick's listener is known.
    private static void planVoices(Listener here) {
        int edited = RECEIVERS_EDITED.get();
        if (edited != heldReceiversAt) {
            heldReceivers = receivers.values().toArray(new ClientAudioReceiver[0]);
            heldReceiversAt = edited;
        }
        if (here == null) {
            VOICES.nothingHeard();
            return;
        }
        if (heldReceivers.length == 0 && !VOICES.watching()) return;
        Ear ear = here.ear();
        VOICES.tick(heldReceivers, ear.x(), ear.y(), ear.z(), here.feetY(), ear.yaw(), StreamingSlots.voiceSlots());
    }

    public static final class Carrier {
        private volatile int entityId;
        private volatile boolean heldInHand;
        private volatile double x;
        private volatile double y;
        private volatile double z;
        private volatile float yaw;
        private volatile List<SpeakerId> reach = List.of();
        private final PortableMiniBlockEntity view;

        Carrier(BlockPos pos) {
            this.view = new PortableMiniBlockEntity(pos,
                    ModBlocks.speaker(SpeakerKind.PORTABLE_MINI).get().defaultBlockState());
        }

        public int entityId() {
            return entityId;
        }

        public boolean heldInHand() {
            return heldInHand;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        public float yaw() {
            return yaw;
        }

        public PortableMiniBlockEntity view() {
            return view;
        }

        void follow(Entity entity) {
            int blockX = (int) Math.floor(x);
            int blockY = (int) Math.floor(y);
            int blockZ = (int) Math.floor(z);
            x = entity.getX();
            y = entity.getY() + 1.0;
            z = entity.getZ();
            yaw = entity.getYRot();
            int nextX = (int) Math.floor(x);
            int nextY = (int) Math.floor(y);
            int nextZ = (int) Math.floor(z);
            if (reach.isEmpty() || nextX != blockX || nextY != blockY || nextZ != blockZ) {
                reach = List.of(new SpeakerId(nextX, nextY, nextZ));
            }
        }
    }

    private static final Map<BlockPos, Carrier> CARRIERS = new ConcurrentHashMap<>();

    public static void updateCarrier(PortableCarrierS2CPacket packet) {
        int slot = PortableAudio.slot(packet.virtualPos());
        if (slot < 0) return;
        if (!packet.active()) {
            CARRIERS.remove(packet.virtualPos());
            PortableAudio.CLIENT.clear(slot);
            return;
        }
        Carrier carrier = CARRIERS.computeIfAbsent(packet.virtualPos().immutable(), Carrier::new);
        carrier.entityId = packet.entityId();
        carrier.heldInHand = packet.heldInHand();
        PortableAudio.CLIENT.set(slot, packet.entityId());
        Minecraft mc = Minecraft.getInstance();
        Entity entity = mc.level == null ? null : mc.level.getEntity(packet.entityId());
        if (entity != null) carrier.follow(entity);
        ReceiverState controls = carrier.view.receiverState();
        controls.setVolume(packet.volume());
        controls.setLoopMode(packet.loopMode());
        controls.setShuffle(packet.shuffle());
        controls.setLevelling(packet.levelling());
        controls.setLocked(packet.locked());
        controls.setOwnerUUID(packet.owner());
        carrier.view.setPlaying(packet.playing());
    }

    public static @Nullable Carrier carrier(BlockPos pos) {
        return pos == null ? null : CARRIERS.get(pos);
    }

    private static void refreshCarriers(Minecraft minecraft) {
        if (minecraft.level == null || CARRIERS.isEmpty()) return;
        for (Carrier carrier : CARRIERS.values()) {
            Entity entity = minecraft.level.getEntity(carrier.entityId);
            if (entity != null) carrier.follow(entity);
        }
    }

    // Where the game's sound engine hears: the camera, which in third person sits behind the player's eyes. Its yaw is
    // read from its left side, which stays level when it looks straight up or down.
    private record Ear(double x, double y, double z, float yaw) {
        static Ear ofCamera() {
            Camera camera = Cameras.main();
            Vec3 at = Cameras.position(camera);
            Vector3fc left = Cameras.left(camera);
            return new Ear(at.x, at.y, at.z, (float) Math.toDegrees(Math.atan2(left.z(), left.x())));
        }
    }

    private record Listener(double x, double feetY, double eyeY, double z, double night, Ear ear) {}

    private static volatile Listener listener;

    public static void tick(Minecraft minecraft) {
        Player player = minecraft.player;
        Listener now = QuietExit.closing() || minecraft.level == null || player == null
                || minecraft.getConnection() == null ? null
                : new Listener(player.getX(), player.getY(), player.getEyeY(), player.getZ(),
                        WorldNight.of(minecraft.level), Ear.ofCamera());
        if (now == null && !receivers.isEmpty()) clear();
        listener = now;
        refreshCarriers(minecraft);
        ListenerStreams.tick();
        long nanos = System.nanoTime();
        receivers.forEach((pos, receiver) -> {
            if (now != null && ReceiverContact.silent(receiver.heardNanos, receiver.syncNanos())
                    && !inEarshot(now, receiver)) {
                if (dropReceiver(pos, receiver)) {
                    ListenerStreams.left(pos);
                    receiver.destroy();
                }
                return;
            }
            if (idle(receiver)) stopIdle(receiver);
            SilenceTally.Window window = receiver.silence.close(nanos);
            if (window != null) {
                LoggerFactory.getLogger("Soundstage").info(window.describe("receiver " + pos.toShortString(),
                        receiver.leadFrames * AudibleClock.FRAME_MILLIS));
            }
        });
        planVoices(now);
    }

    // Nothing has come for a moment: stopped or paused, so it holds no voice and its speakers hold no sound source.
    static boolean idle(ClientAudioReceiver receiver) {
        return ReceiverContact.idle(receiver.heardNanos, receiver.syncNanos());
    }

    // The sources go, keeping the place the speakers had played to, so the sound resumes from there.
    private static void stopIdle(ClientAudioReceiver receiver) {
        synchronized (receiver) {
            if (receiver.destroyed || receiver.streams.isEmpty()) return;
            holdPlace(receiver, receiver.ring.highestSequence());
            releaseAll(receiver);
        }
    }

    // Judged as the server sends, by the bound its declared speakers give; one not yet declared is out of earshot.
    private static boolean inEarshot(Listener here, ClientAudioReceiver receiver) {
        return reaches(here, receiver.receiverPos, 0.0, false);
    }

    // Within the bound and margin of the nearest declared speaker, or of a carried Mini's carrier, from the eyes as the
    // server measures. Before its settings are handled a receiver counts as `undeclared`: its sound may lead them.
    private static boolean reaches(Listener here, BlockPos receiverPos, double beyond, boolean undeclared) {
        Heard heard = HEARD.get(receiverPos);
        if (heard == null) return undeclared;
        ClientAudioReceiver receiver = receivers.get(receiverPos);
        int crossover = receiver != null ? receiver.crossoverHz : SpeakerCrossovers.DEFAULT_HZ;
        double radius = heard.sent().blocks(here.night(), crossover) + AcousticsData.current().deliveryMarginBlocks()
                + beyond;
        Carrier carried = PortableAudio.isVirtualPos(receiverPos) ? CARRIERS.get(receiverPos) : null;
        if (carried != null) return HearingLimit.inReach(here.x(), here.eyeY(), here.z(), carried.reach, radius);
        return heard.speakers().within(here.x(), here.eyeY(), here.z(), radius);
    }

    private record Declared(BlockPos receiver, SpeakerSettingsS2CPacket.Speaker speaker) {}

    // Each speaker's channel, delay and placement as the server holds them, kept whether or not its chunk is loaded.
    private static final Map<BlockPos, Declared> DECLARED = new ConcurrentHashMap<>();
    // How far the server sends a receiver's sound at the level's time of day, worked out again as the sky changes.
    private static final class Sent {
        private final DeliveryBound bound;
        private final int volume;
        private final double liftDb;
        private final int limit;
        private double night = Double.NaN;
        private int crossover = Integer.MIN_VALUE;
        private double blocks;

        Sent(DeliveryBound bound, int volume, double liftDb, int limit) {
            this.bound = bound;
            this.volume = volume;
            this.liftDb = liftDb;
            this.limit = limit;
        }

        synchronized double blocks(double nightNow, int crossoverHz) {
            if (nightNow != night || crossoverHz != crossover) {
                bound.crossover(crossoverHz);
                blocks = bound.blocks(volume, liftDb, limit, nightNow);
                night = nightNow;
                crossover = crossoverHz;
            }
            return blocks;
        }
    }

    // What the server declared of each receiver and its speakers, and how far its sound is sent: the bound is built
    // again from the declaration whenever the sound model in use is another.
    private static final class Heard {
        private final SpeakerSettingsS2CPacket packet;
        private final long revision;
        private final List<BlockPos> positions;
        private final List<SpeakerAcoustics> kinds;
        private final List<Integer> trims;
        private final MemberBoxes speakers;
        private final double liftDb;
        private AcousticsData model;
        private Sent sent;

        private Heard(SpeakerSettingsS2CPacket packet, List<BlockPos> positions, List<SpeakerAcoustics> kinds,
                      List<Integer> trims, MemberBoxes speakers) {
            this.packet = packet;
            this.revision = packet.revision();
            this.positions = positions;
            this.kinds = kinds;
            this.trims = trims;
            this.speakers = speakers;
            this.liftDb = PlayedLevel.db(packet.lift());
        }

        static Heard of(SpeakerSettingsS2CPacket packet) {
            int n = packet.speakers().size();
            List<BlockPos> positions = new ArrayList<>(n);
            List<SpeakerAcoustics> kinds = new ArrayList<>(n);
            List<Integer> trims = new ArrayList<>(n);
            MemberBoxes boxes = new MemberBoxes();
            for (SpeakerSettingsS2CPacket.Speaker speaker : packet.speakers()) {
                positions.add(speaker.pos());
                kinds.add(speaker.kind());
                trims.add(speaker.trim());
                boxes.add(speaker.pos().getX(), speaker.pos().getY(), speaker.pos().getZ());
            }
            boxes.finish();
            return new Heard(packet, List.copyOf(positions), List.copyOf(kinds), List.copyOf(trims), boxes);
        }

        float master() {
            return (float) AcousticsData.current().volume().playedGain(packet.volume(), liftDb);
        }

        int limit() {
            return packet.reachCap();
        }

        long revision() {
            return revision;
        }

        List<BlockPos> positions() {
            return positions;
        }

        List<SpeakerAcoustics> kinds() {
            return kinds;
        }

        List<Integer> trims() {
            return trims;
        }

        MemberBoxes speakers() {
            return speakers;
        }

        synchronized Sent sent() {
            AcousticsData now = AcousticsData.current();
            if (sent == null || model != now) {
                DeliveryBound bound = new DeliveryBound(now);
                for (SpeakerSettingsS2CPacket.Speaker speaker : packet.speakers()) {
                    bound.add(speaker.kind(), speaker.trim(), speaker.channel(), speaker.delayFrames(),
                            speaker.placement(), speaker.pos().getX() + 0.5, speaker.pos().getY() + 0.5,
                            speaker.pos().getZ() + 0.5);
                }
                sent = new Sent(bound, packet.volume(), liftDb, packet.reachCap());
                model = now;
            }
            return sent;
        }
    }

    private static final Map<BlockPos, Heard> HEARD = new ConcurrentHashMap<>();
    private static volatile int lastLimit = ReachLimit.DEFAULT;

    // The one place a receiver's master gain is read, for every kind of stream: the server's sound, a share, a
    // station each listener fetches.
    public static float masterGain(BlockPos receiver) {
        Heard heard = receiver == null ? null : HEARD.get(receiver);
        return heard != null ? heard.master() : 1.0f;
    }

    // The server's reach limit as it last declared it, 0 when there is none.
    public static int reachLimit(BlockPos receiver) {
        Heard heard = receiver == null ? null : HEARD.get(receiver);
        return heard != null ? heard.limit() : lastLimit;
    }

    // The widest the limit allows, as it last declared it: the whole setting's range when there is none.
    public static int reachCap(BlockPos receiver) {
        Heard heard = receiver == null ? null : HEARD.get(receiver);
        return ReachLimit.capBlocks(heard != null ? heard.limit() : lastLimit);
    }

    public static void declareSpeakers(SpeakerSettingsS2CPacket packet) {
        HEARD.put(packet.receiverPos(), Heard.of(packet));
        lastLimit = packet.reachCap();
        DECLARED.values().removeIf(held -> held.receiver().equals(packet.receiverPos()));
        for (SpeakerSettingsS2CPacket.Speaker speaker : packet.speakers()) {
            DECLARED.put(speaker.pos(), new Declared(packet.receiverPos(), speaker));
        }
        ClientAudioReceiver receiver = receivers.get(packet.receiverPos());
        if (receiver != null) {
            synchronized (receiver) {
                if (!receiver.destroyed && receiver.wantedRevision == packet.revision()) {
                    declare(receiver, packet.revision(), receiver.crossoverHz);
                }
            }
            receiver.followDeclared(packet.speakers());
        }
    }

    public static @Nullable SpeakerSettingsS2CPacket.Speaker declared(BlockPos speaker) {
        Declared held = DECLARED.get(speaker);
        return held == null ? null : held.speaker();
    }

    public static void clear() {
        listener = null;
        VOICES.forget();
        ListenerStreams.clear();
        DECLARED.clear();
        HEARD.clear();
        CARRIERS.clear();
        PortableAudio.CLIENT.clearAll();
        for (BlockPos pos : receivers.keySet()) {
            removeReceiver(pos);
        }
    }

    // The engine refuses to start a stream at no volume; retrying then only makes streams for nothing.
    private static boolean speakersMuted() {
        Options options = Minecraft.getInstance().options;
        return options.getSoundSourceVolume(SoundSource.MASTER) <= 0f
                || options.getSoundSourceVolume(SoundSource.RECORDS) <= 0f;
    }

    public static boolean hearsAny() {
        return !receivers.isEmpty();
    }

    public static Collection<ClientAudioReceiver> receivers() {
        return receivers.values();
    }

    public static ClientAudioReceiver getReceiver(BlockPos pos) {
        return receivers.get(pos);
    }

    public static void removeReceiver(BlockPos pos) {
        ListenerStreams.left(pos);
        ClientAudioReceiver receiver = receivers.remove(pos);
        if (receiver != null) {
            RECEIVERS_EDITED.incrementAndGet();
            receiver.destroy();
        }
    }

    private static final double FORGET_BEYOND = 16;

    private static boolean heard(BlockPos receiverPos, Listener here) {
        if (receivers.containsKey(receiverPos)) {
            if (reaches(here, receiverPos, FORGET_BEYOND, true)) return true;
            removeReceiver(receiverPos);
            return false;
        }
        return reaches(here, receiverPos, 0.0, true) && HearingLimit.admits(false, receivers.size());
    }

    private static final AtomicBoolean THREAD_REPORTED =
            new AtomicBoolean();
    private static final AtomicBoolean UNAVAILABLE_REPORTED =
            new AtomicBoolean();
    private static boolean unavailableTold;
    private static void reportAudioUnavailable() {
        if (!UNAVAILABLE_REPORTED.compareAndSet(false, true)) return;
        LoggerFactory.getLogger("Soundstage").error(
                "Soundstage cannot play audio on this system: the Opus native library did not load for this "
                        + "platform, so incoming audio is being dropped.", OpusCodec.unavailableCause());
    }

    // Told once a launch, on the first world joined, so nobody waits for sound that can't come.
    public static void joined(LocalPlayer player) {
        if (unavailableTold || SoundSupport.available()) return;
        unavailableTold = true;
        String system = SoundSupport.unsupportedSystem();
        MutableComponent message = system != null
                ? Component.translatable("chat.soundstage.unsupported_computer", system)
                : Component.translatable("chat.soundstage.audio_unavailable");
        PlayerMessage.chat(player, message.withStyle(ChatFormatting.RED));
    }

    // Runs on the connection's thread: it reads nothing of the world, and where the player is comes from tick().
    public static void handlePacket(AudioPacket packet) {
        if (!OpusCodec.available()) {
            reportAudioUnavailable();
            return;
        }
        Listener here = listener;
        if (here == null || QuietExit.closing()) return;
        if (!THREAD_REPORTED.getAndSet(true)) {
            LoggerFactory.getLogger("Soundstage").info("audio packets are handled on {}{}",
                    Thread.currentThread().getName(),
                    Minecraft.getInstance().isSameThread() ? " (the main thread)" : " (not the main thread)");
        }
        if (!heard(packet.receiverPos, here)) return;
        ClientAudioReceiver receiver = receiverFor(packet.receiverPos);

        synchronized (receiver) {
            if (receiver.destroyed) {
                return;
            }
            if (listener == null) {
                dropReceiver(receiver.receiverPos, receiver);
                receiver.destroy();
                return;
            }
            // Sound from the server means it fetches what plays now, whatever this game fetched before.
            if (receiver.listening != null) stopListening(receiver);
            declare(receiver, packet.revision, packet.crossoverHz);
            if (packet.stream != receiver.stream) {
                receiver.stream = packet.stream;
                receiver.resetDecoders();
                receiver.mastering.reset();
            }
            byte[] rawPcm = receiver.decoder.decodeLittleEndian(packet.opusData);
            short[] mono = receiver.decodeMono(packet.opusData);
            // Every decoder takes every frame, so the surround channels stay in step when one stereo frame fails.
            short[] surround = receiver.decodeSurround(packet.surround);
            play(receiver, packet.sequenceNumber, packet.timecodeMillis, packet.resumedAfterGap,
                    packet.flush, rawPcm, surround, mono, packet.mastering);
        }
    }

    // A receiver this player hears plays an item each listener fetches: this game opens it, or stops feeding it.
    public static void handleListen(ListenS2CPacket packet) {
        if (!OpusCodec.available()) {
            reportAudioUnavailable();
            return;
        }
        Listener here = listener;
        if (here == null || QuietExit.closing()) return;
        BlockPos pos = packet.receiverPos();
        if (!packet.names() || !heard(pos, here) || !ListenerStreams.heard(packet.key(), pos)) {
            ListenerStreams.left(pos);
            ClientAudioReceiver held = receivers.get(pos);
            if (held != null) {
                synchronized (held) {
                    if (held.listening != null) stopListening(held);
                }
            }
            return;
        }
        ClientAudioReceiver receiver = receiverFor(pos);
        synchronized (receiver) {
            if (receiver.destroyed) return;
            if (!packet.key().equals(receiver.listening)) {
                startOver(receiver);
                receiver.listening = packet.key();
            }
            declare(receiver, packet.revision(), packet.crossoverHz());
            receiver.listenedMastering = new AudioPacket.ClientMastering(packet.volume(), packet.levelling());
            receiver.heardNanos = receiver.syncNanos();
        }
    }

    // A frame of an item this game fetched itself, for one receiver playing it; on the stream's own thread.
    static void playListened(BlockPos pos, String key, long sequence, byte[] pcm, boolean resumedAfterGap) {
        Listener here = listener;
        if (here == null || QuietExit.closing()) return;
        ClientAudioReceiver receiver = receivers.get(pos);
        if (receiver == null) return;
        synchronized (receiver) {
            if (receiver.destroyed || !key.equals(receiver.listening)) return;
            play(receiver, sequence, sequence * AudibleClock.FRAME_MILLIS, resumedAfterGap, false, pcm.clone(), null,
                    null, receiver.listenedMastering);
        }
    }

    private static void stopListening(ClientAudioReceiver receiver) {
        ListenerStreams.left(receiver.receiverPos);
        receiver.listening = null;
        startOver(receiver);
    }

    // Nothing heard before carries on: the ring, the renders and the engine's queued sound start again.
    private static void startOver(ClientAudioReceiver receiver) {
        receiver.arrivalLateness.rebase();
        receiver.ring.clear();
        receiver.effects.reset();
        receiver.forgetRenders();
        receiver.timeline().clear();
        receiver.resumeFloorSequence = -1;
        receiver.resetDecoders();
        receiver.mastering.reset();
        releaseAll(receiver);
    }

    // What the server says is linked, once its settings for this revision are here: an unlinked subwoofer stops
    // crossing the mains over. Under the receiver's lock.
    private static void declare(ClientAudioReceiver receiver, long revision, int crossoverHz) {
        receiver.crossoverHz = crossoverHz;
        receiver.wantedRevision = revision;
        Heard heard = HEARD.get(receiver.receiverPos);
        if (heard == null || heard.revision() != revision || receiver.declaredRevision == revision) return;
        boolean subwoofer = false;
        for (SpeakerAcoustics kind : heard.kinds()) subwoofer |= kind.isSubwoofer();
        receiver.declare(heard.positions(), heard.kinds(), heard.trims());
        receiver.subwooferLinked = subwoofer;
        receiver.heardFrom = heard.positions();
        receiver.declaredRevision = revision;
    }

    // One frame into the receiver's ring and out to its speakers, whoever fetched it; under the receiver's lock.
    private static void play(ClientAudioReceiver receiver, long sequence, long timecodeMillis,
                             boolean resumedAfterGap, boolean flush, byte[] rawPcm, short[] surround, short[] mono,
                             AudioPacket.ClientMastering clientMastering) {
        long nowNanos = receiver.syncNanos();
        receiver.heardNanos = nowNanos;
        boolean renumbered = ReceiverContact.renumbered(sequence, receiver.ring.lowestSequence());
        if (sequence == 0 || renumbered || resumedAfterGap || flush) {
            receiver.arrivalLateness.rebase();
        }
        receiver.arrivalLateness.observe(sequence, nowNanos);
        int recommendedLead = receiver.arrivalLateness.leadFrames(
                nowNanos, StreamSyncState.PREROLL_FRAMES);
        receiver.latenessFrames = (int) (receiver.arrivalLateness.peakLatenessNanos(nowNanos)
                / AudibleClock.FRAME_NANOS);

        if (sequence == 0 || renumbered || flush) {
            receiver.ring.clear();
            receiver.forgetRenders();
            receiver.timeline().clear();
            receiver.resumeFloorSequence = -1;
            // The old position's sound queued in the engine would play on through the hold for the new one.
            releaseAll(receiver);
        }

        receiver.timeline().record(sequence, timecodeMillis);

        if (rawPcm != null) {
            if (clientMastering != null) {
                receiver.mastering.master(rawPcm, mono, clientMastering.volume(), clientMastering.levelling());
            } else {
                receiver.mastering.reset();
            }
        }

        if (rawPcm != null) {
            receiver.addSequence(sequence, rawPcm, surround, mono);
            receiver.refreshSurroundLayout();

            ClientAudioReceiver.VoicePlan voices = receiver.voices;

            long previousPacketNanos = receiver.lastPacketNanos;
            long sinceLast = previousPacketNanos == 0L ? 0L : nowNanos - previousPacketNanos;
            receiver.lastPacketNanos = nowNanos;
            long starvedMillis = receiver.edgeStarvedMillis(nowNanos);
            if (ReceiverRestart.due(resumedAfterGap, sinceLast, receiver.leadFrames, starvedMillis,
                    recommendedLead)) {
                if (!receiver.streams.isEmpty()) {
                    for (StreamingSoundInstance held : receiver.streams.values()) held.setNeedsRestart(true);
                    holdPlace(receiver, sequence);
                }
            }

            // A muted player hears nothing, and below 1.21.11 the engine refuses each start, so none is made.
            if (speakersMuted()) {
                if (!receiver.streams.isEmpty()) releaseAll(receiver);
                return;
            }

            if (receiver.everyStreamStalled()) {
                for (StreamingSoundInstance held : receiver.streams.values()) {
                    held.setNeedsRestart(true);
                }
            }

            boolean wholeGroupStarting = receiver.streams.isEmpty() || everyStreamRestarts(receiver);
            if (wholeGroupStarting) {
                receiver.leadFrames = recommendedLead;
                long lowest = receiver.ring.lowestSequence();
                long floor = receiver.resumeFloorSequence;
                long ready = ReceiverRestart.ready(floor, lowest, receiver.ring.highestSequence(),
                        receiver.ring.size());
                if (ready < receiver.leadFrames) {
                    if (floor != -1) releaseAll(receiver);
                    return;
                }
            }

            Set<BlockPos> targetSet = voices.targets();
            boolean deviceClockJoin = JitterAudioStream.canAlignJoin(receiver);
            // Without the device clock one stream cannot start in step with playing ones, joining or restarting.
            if (!receiver.streams.isEmpty() && !deviceClockJoin
                    && (joins(receiver, targetSet) || anyStreamRestarts(receiver))) {
                for (StreamingSoundInstance held : receiver.streams.values()) {
                    held.setNeedsRestart(true);
                }
            }
            receiver.lastDispatchTargets = targetSet;
            boolean restartingWholeGroup = !receiver.streams.isEmpty() && everyStreamRestarts(receiver);
            long dispatchAnchor = receiver.getGroupStartSequence();
            MinecraftSpeakerHost host = new MinecraftSpeakerHost(receiver, dispatchAnchor,
                    deviceClockJoin && !restartingWholeGroup);
            SpeakerDispatch.reconcile(host, voices.ordered(), targetSet);
            host.seal();
        }
    }

    // A restart resumes where the speakers had played to, as far as the ring can still give it.
    private static void holdPlace(ClientAudioReceiver receiver, long sequence) {
        long played = -1;
        for (StreamingSoundInstance held : receiver.streams.values()) {
            if (held.getJitterStream() != null) {
                played = Math.max(played, held.getJitterStream().getNextSequenceToRead());
            }
        }
        receiver.resumeFloorSequence = ReceiverRestart.resumeFloor(sequence, played, receiver.resumeFloorSequence,
                receiver.ring.highestSequence(), receiver.leadFrames);
    }

    private static boolean joins(ClientAudioReceiver receiver, Set<BlockPos> targets) {
        for (BlockPos target : targets) {
            if (!receiver.lastDispatchTargets.contains(target)) return true;
        }
        return false;
    }

    private static boolean anyStreamRestarts(ClientAudioReceiver receiver) {
        for (StreamingSoundInstance held : receiver.streams.values()) {
            if (held.isNeedsRestart()) return true;
        }
        return false;
    }

    private static boolean everyStreamRestarts(ClientAudioReceiver receiver) {
        for (StreamingSoundInstance held : receiver.streams.values()) {
            if (!held.isNeedsRestart()) return false;
        }
        return true;
    }

    private static void releaseAll(ClientAudioReceiver receiver) {
        if (receiver.streams.isEmpty()) return;
        MinecraftSpeakerHost stopping = new MinecraftSpeakerHost(receiver, -1L, false);
        for (BlockPos held : new ArrayList<>(receiver.streams.keySet())) {
            stopping.release(held);
        }
    }

    private static final class MinecraftSpeakerHost implements SpeakerHost<BlockPos> {
        private final ClientAudioReceiver receiver;
        private final long dispatchAnchor;
        private final boolean alignIndividualStarts;
        // One per dispatch, shared by every stream it founds; made only once it founds one.
        private GroupStartClock groupStart;

        MinecraftSpeakerHost(ClientAudioReceiver receiver, long dispatchAnchor, boolean alignIndividualStarts) {
            this.receiver = receiver;
            this.dispatchAnchor = dispatchAnchor;
            this.alignIndividualStarts = alignIndividualStarts;
        }

        void seal() {
            if (groupStart != null) groupStart.seal();
        }

        @Override
        public Collection<BlockPos> heldSpeakers() {
            return receiver.streams.keySet();
        }

        @Override
        public boolean holds(BlockPos speaker) {
            return receiver.streams.containsKey(speaker);
        }

        @Override
        public boolean needsRestart(BlockPos speaker) {
            StreamingSoundInstance stream = receiver.streams.get(speaker);
            return stream != null && stream.isNeedsRestart();
        }

        @Override
        public boolean hasLostItsChannel(BlockPos speaker) {
            StreamingSoundInstance stream = receiver.streams.get(speaker);
            return stream != null && !stream.isPendingStart() && !stream.isChannelOpen();
        }

        @Override
        public void release(BlockPos speaker) {
            StreamingSoundInstance stream = receiver.streams.remove(speaker);
            if (stream == null) return;
            receiver.forgetDeviceClock(stream);
            Minecraft.getInstance().execute(() -> Minecraft.getInstance().getSoundManager().stop(stream));
        }

        @Override
        public void begin(BlockPos pos) {
            ClientSpeaker declared = receiver.speaker(pos);
            if (declared == null || declared.acoustics() == null) return;
            if (!declared.mayVoice(StreamingSlots.released())) return;

            StreamingSoundInstance stream = StreamingSoundInstance.create(declared, receiver);
            stream.setAlignToPlayingGroup(alignIndividualStarts && !receiver.streams.isEmpty());
            if (!stream.isAlignToPlayingGroup()) {
                if (groupStart == null) groupStart = new GroupStartClock();
                stream.setGroupStart(groupStart);
                groupStart.expectOne();
            }
            stream.setStartAnchorSequence(dispatchAnchor);
            receiver.streams.put(pos, stream);
            Minecraft.getInstance().execute(() -> {
                stream.followDeclared();
                long released = StreamingSlots.released();
                Minecraft.getInstance().getSoundManager().play(stream);
                // The engine opens the stream inside play when it has a slot; one still unopened had none.
                if (stream.isPendingStart()) receiver.withhold(stream, released);
            });
        }

        @Override
        public void keepAlive() {
            long now = receiver.syncMillis();
            for (StreamingSoundInstance s : receiver.streams.values()) {
                s.notifyPacketReceived(now);
            }
        }
    }
}
