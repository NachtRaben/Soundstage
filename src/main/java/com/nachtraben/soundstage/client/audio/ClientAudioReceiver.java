package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.ArrivalLateness;
import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.ConfigurationRender;
import com.nachtraben.soundstage.core.DeviceClockTimeline;
import com.nachtraben.soundstage.core.HeardDelays;
import com.nachtraben.soundstage.core.EffectsShare;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.PcmRing;
import com.nachtraben.soundstage.core.PlayedMasters;
import com.nachtraben.soundstage.core.ReceiverContact;
import com.nachtraben.soundstage.core.ReceiverNeedles;
import com.nachtraben.soundstage.core.RingWalk;
import com.nachtraben.soundstage.core.acoustics.LiveRegions;
import com.nachtraben.soundstage.core.acoustics.model.Regions;
import com.nachtraben.soundstage.core.SilenceTally;
import com.nachtraben.soundstage.core.HeldClock;
import com.nachtraben.soundstage.core.SmoothedHead;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.SpeakerOutput;
import com.nachtraben.soundstage.core.StartPhaseGrid;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.nachtraben.soundstage.core.SurroundDownmix;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.video.AudioTimeline;
import com.nachtraben.soundstage.network.AudioPacket;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongFunction;

public class ClientAudioReceiver {

    public final BlockPos receiverPos;
    public final OpusCodec.Decoder decoder;

    public final PcmRing ring = new PcmRing();

    public final Mastering mastering = new Mastering();

    public AudioPacket.Stream stream = AudioPacket.Stream.SERVER;
    // The item this game fetches itself for this receiver, and how the server says it sounds here; null when the
    // server sends the sound.
    public String listening;
    AudioPacket.ClientMastering listenedMastering;
    // The speakers the server declared, voiced or not; the renderer animates these.
    public final Map<BlockPos, ClientSpeaker> speakers = new ConcurrentHashMap<>();

    // The declared speakers that hold a sound-engine voice now.
    public final Map<BlockPos, StreamingSoundInstance> streams = new ConcurrentHashMap<>();

    public ClientSpeaker speaker(BlockPos pos) {
        return speakers.get(pos);
    }

    // The declared speakers as an array for the tick's plan, made again only when the set changes.
    private volatile ClientSpeaker[] declaredSpeakers = new ClientSpeaker[0];
    private volatile int declaredEdits;

    ClientSpeaker[] declaredSpeakers() {
        return declaredSpeakers;
    }

    int declaredEdits() {
        return declaredEdits;
    }

    private void declaredChanged() {
        declaredSpeakers = speakers.values().toArray(new ClientSpeaker[0]);
        declaredEdits++;
    }

    // Which declared speakers the voice budget gives a voice, loudest first; set by the main thread's tick.
    record VoicePlan(List<BlockPos> ordered, Set<BlockPos> targets) {
        static final VoicePlan NONE = new VoicePlan(List.of(), Set.of());
    }

    volatile VoicePlan voices = VoicePlan.NONE;
    // The main thread's: the edits to the declared speakers the last plan saw.
    int plannedEdits;

    // The receiver's own master gain on LavaPlayer's curve, as the server declared its volume, whatever the stream.
    // The main thread's planner state for this receiver, kept across ticks.
    final AcousticsPlanner.Receiver plan = new AcousticsPlanner.Receiver();

    public float masterGain() {
        return AudioDecoder.masterGain(receiverPos);
    }

    boolean everyStreamStalled() {
        if (streams.isEmpty()) return false;
        for (StreamingSoundInstance stream : streams.values()) {
            if (stream.isChannelOpen() || stream.isPendingStart()) return false;
        }
        return true;
    }

    // What the server says is linked, with each speaker's kind and trim; under the receiver's lock.
    void declare(List<BlockPos> linked, List<SpeakerAcoustics> acoustics, List<Integer> volumes) {
        boolean added = false;
        for (int i = 0; i < linked.size(); i++) {
            BlockPos pos = linked.get(i);
            ClientSpeaker speaker = speakers.get(pos);
            if (speaker == null) {
                speaker = new ClientSpeaker(pos, this);
                speakers.put(pos, speaker);
                // Read after it is visible, so a settings packet handled meanwhile on the main thread is not missed.
                speaker.applyDeclared();
                added = true;
            }
            speaker.applyAcoustics(i < acoustics.size() ? acoustics.get(i) : null);
            speaker.setTrimPercent(i < volumes.size() ? volumes.get(i) : 100);
        }
        if (added || speakers.size() != linked.size()) {
            forgetUndeclared(linked);
            declaredChanged();
        }
    }

    private void forgetUndeclared(List<BlockPos> linked) {
        for (var it = speakers.values().iterator(); it.hasNext(); ) {
            ClientSpeaker speaker = it.next();
            if (linked.contains(speaker.pos())) continue;
            it.remove();
            releaseAnimation(speaker.animationKey());
        }
    }

    // On the main thread, from the speaker settings, voiced or not.
    void followDeclared(List<SpeakerSettingsS2CPacket.Speaker> declared) {
        for (SpeakerSettingsS2CPacket.Speaker settings : declared) {
            ClientSpeaker speaker = speakers.get(settings.pos());
            if (speaker != null) speaker.applyDeclared();
        }
    }

    // The engine started no stream for this voice: its speaker stays declared, unvoiced, until a slot is released.
    void withhold(StreamingSoundInstance stream, long slotsReleased) {
        synchronized (this) {
            if (!streams.remove(stream.getPos(), stream)) return;
            forgetDeviceClock(stream);
            stream.markWithheld();
            stream.getSpeaker().withhold(slotsReleased);
        }
    }

    // A withheld voice the engine opened after all, as when another mod defers the game's start of a sound: it is the
    // speaker's voice again, unless the speaker has begun another since or the receiver is gone.
    boolean rejoin(StreamingSoundInstance stream) {
        synchronized (this) {
            if (destroyed || speakers.get(stream.getPos()) != stream.getSpeaker()) return false;
            return streams.putIfAbsent(stream.getPos(), stream) == null;
        }
    }

    private final AudioTimeline timeline = new AudioTimeline();

    public AudioTimeline timeline() {
        return timeline;
    }

    private static final int ANIMATIONS_BEFORE_PRUNE = 16;

    private final Map<SpeakerAnimation.Key, SpeakerAnimation> animations = new ConcurrentHashMap<>();
    // The sound model the voicing filters and cone filters below were built from.
    private volatile AcousticsData builtFrom = AcousticsData.current();

    // A new model rebuilds the filters it shapes: each configuration renders and each cone traces afresh.
    private AcousticsData followModel() {
        AcousticsData now = AcousticsData.current();
        if (now != builtFrom) {
            synchronized (renders) {
                if (now != builtFrom) {
                    renders.clear();
                    for (SpeakerAnimation animation : animations.values()) animation.clear();
                    animations.clear();
                    builtFrom = now;
                }
            }
        }
        return now;
    }

    SpeakerAnimation animationFor(SpeakerAnimation.Key key) {
        AcousticsData model = followModel();
        SpeakerAnimation animation = animations.get(key);
        if (animation != null) return animation;
        if (animations.size() >= ANIMATIONS_BEFORE_PRUNE) pruneAnimations(key);
        return animations.computeIfAbsent(key, k -> new SpeakerAnimation(k, model));
    }

    private void pruneAnimations(SpeakerAnimation.Key keep) {
        Set<SpeakerAnimation.Key> used = new HashSet<>();
        used.add(keep);
        for (ClientSpeaker speaker : speakers.values()) used.add(speaker.animationKey());
        animations.keySet().retainAll(used);
    }

    public volatile int crossoverHz = SpeakerCrossovers.DEFAULT_HZ;

    final ConfigurationRender.Frames frames = new ConfigurationRender.Frames() {
        @Override
        public byte[] stereo(long sequence) {
            return ring.get(sequence);
        }

        @Override
        public short[] surround(long sequence) {
            return ring.surround(sequence);
        }

        @Override
        public short[] mono(long sequence) {
            return ring.mono(sequence);
        }
    };

    private static final int RENDERS_BEFORE_PRUNE = 16;

    private final Map<ConfigurationRender.Config, ConfigurationRender> renders = new ConcurrentHashMap<>();

    ConfigurationRender renderFor(ConfigurationRender.Config config) {
        AcousticsData model = followModel();
        ConfigurationRender render = renders.get(config);
        if (render != null) return render;
        if (renders.size() >= RENDERS_BEFORE_PRUNE) pruneRenders();
        return renders.computeIfAbsent(config, c -> new ConfigurationRender(c, OpusCodec.SAMPLE_RATE, model));
    }

    private void pruneRenders() {
        Set<ConfigurationRender.Config> used = new HashSet<>();
        for (ClientSpeaker speaker : speakers.values()) used.add(speaker.renderConfig());
        renders.keySet().retainAll(used);
    }

    void forgetRenders() {
        renders.clear();
        for (SpeakerAnimation animation : animations.values()) animation.clear();
        needles.startOver();
        masters.clear();
    }

    private void releaseAnimation(SpeakerAnimation.Key key) {
        for (ClientSpeaker other : speakers.values()) {
            if (key.equals(other.animationKey())) return;
        }
        SpeakerAnimation dropped = animations.remove(key);
        if (dropped != null) dropped.clear();
    }

    private final Map<BlockPos, DeviceClockObservation> deviceClockObservations =
            new ConcurrentHashMap<>();

    private record DeviceClockObservation(StreamingSoundInstance stream,
                                          DeviceClockTimeline.Point point) {}

    void recordDeviceClock(StreamingSoundInstance stream, double groupSample,
                           long deviceClockNanos) {
        BlockPos pos = stream.getPos();
        if (streams.get(pos) == stream) {
            deviceClockObservations.put(pos, new DeviceClockObservation(
                    stream, new DeviceClockTimeline.Point(groupSample, deviceClockNanos)));
        }
    }

    void forgetDeviceClock(StreamingSoundInstance stream) {
        deviceClockObservations.computeIfPresent(stream.getPos(), (pos, observation) ->
                observation.stream() == stream ? null : observation);
        mixerObservations.computeIfPresent(stream.getPos(), (pos, observation) ->
                observation.stream() == stream ? null : observation);
    }

    static final long NO_DEVICE_CLOCK = Long.MIN_VALUE;

    static final long HEARD_FROM_DEVICE_CLOCK = Long.MIN_VALUE;

    private record MixerObservation(StreamingSoundInstance stream, double groupSample,
                                    HeardDelays heardDelays, long deviceClockNanos, long heardAtNanos,
                                    double handedEndSample, long sampledAtNanos) {}

    private final Map<BlockPos, MixerObservation> mixerObservations = new ConcurrentHashMap<>();

    void recordMixer(StreamingSoundInstance stream, double groupSample, HeardDelays heardDelays,
                     long deviceClockNanos, long heardAtNanos, double handedEndSample, long sampledAtNanos) {
        BlockPos pos = stream.getPos();
        if (streams.get(pos) == stream) {
            mixerObservations.put(pos, new MixerObservation(stream, groupSample, heardDelays,
                    deviceClockNanos, heardAtNanos, handedEndSample, sampledAtNanos));
        }
    }

    public static final double NO_OWN_SEQUENCE = Double.NEGATIVE_INFINITY;

    double ownSequenceAt(StreamingSoundInstance stream, double groupSequence) {
        MixerObservation observation = mixerObservations.get(stream.getPos());
        if (observation == null || observation.stream() != stream || observation.heardDelays() == null
                || System.nanoTime() - observation.sampledAtNanos() > MIXER_FRESH_NANOS) {
            return NO_OWN_SEQUENCE;
        }
        double delay = observation.heardDelays().delayAt(groupSequence * AudibleClock.FRAME_SAMPLES);
        if (delay == HeardDelays.UNKNOWN) return NO_OWN_SEQUENCE;
        return Double.isNaN(delay) ? Double.NaN : groupSequence - delay;
    }

    boolean hasDeviceClockReference() {
        for (var entry : deviceClockObservations.entrySet()) {
            DeviceClockObservation observation = entry.getValue();
            if (streams.get(entry.getKey()) == observation.stream()) return true;
        }
        return false;
    }

    OptionalDouble groupSampleAt(long deviceClockNanos, BlockPos joiningSpeaker) {
        ArrayList<DeviceClockTimeline.Point> points = new ArrayList<>();
        for (var entry : deviceClockObservations.entrySet()) {
            if (entry.getKey().equals(joiningSpeaker)) continue;
            DeviceClockObservation observation = entry.getValue();
            if (streams.get(entry.getKey()) == observation.stream()) {
                points.add(observation.point());
            }
        }
        return DeviceClockTimeline.medianAt(points, deviceClockNanos, OpusCodec.SAMPLE_RATE,
                250_000_000L);
    }

    private final AudibleClock audibleClock = new AudibleClock();

    private final AudibleClock.Positions heardPositions = new AudibleClock.Positions();

    private static final long MIXER_FRESH_NANOS = 250_000_000L;


    private final ReceiverNeedles needles = new ReceiverNeedles();
    private final PlayedMasters masters = new PlayedMasters();
    private final LongFunction<byte[]> ringFrames = ring::get;

    private LiveRegions live;
    private RingWalk liveWalk;
    private long liveAt;
    private float[] liveLeft;
    private float[] liveRight;

    // The music's level in each region at the heard position, slow and fast, left's regions then right's, in dB against
    // full scale (negative infinity for silence). Only a watched receiver is asked, so nothing is worked out otherwise.
    public void liveLevels(Regions regions, double audible, double[] slowDb, double[] fastDb) {
        long now = System.nanoTime();
        if (live == null || !live.regions().sameEdges(regions)) {
            live = new LiveRegions(regions, OpusCodec.SAMPLE_RATE);
            liveWalk = new RingWalk(LiveRegions.WARMUP_FRAMES);
            liveAt = now;
        }
        boolean fed = false;
        if (liveWalk.advance(audible)) {
            if (liveWalk.restart()) live.reset();
            long last = Long.MIN_VALUE;
            for (long sequence = liveWalk.from(); sequence <= liveWalk.through(); sequence++) {
                byte[] stereo = ring.get(sequence);
                if (stereo == null) continue;
                liveLeft = SpeakerOutput.side(stereo, false, liveLeft);
                liveRight = SpeakerOutput.side(stereo, true, liveRight);
                live.feed(liveLeft, liveRight);
                last = sequence;
            }
            if (last != Long.MIN_VALUE) {
                liveWalk.done(last);
                fed = true;
            }
        }
        if (!fed) live.idle(Math.min(1.0, (now - liveAt) / 1e9));
        liveAt = now;
        live.channelDb(slowDb, fastDb);
    }

    public void dropLive() {
        live = null;
        liveWalk = null;
    }

    // Both needles at the heard position: each call moves them there, or lets them fall while nothing is heard.
    public float sampleLeftLevel(double sequence) {
        needles.show(sequence, syncNanos(), ringFrames);
        return needles.left();
    }

    public float sampleRightLevel(double sequence) {
        needles.show(sequence, syncNanos(), ringFrames);
        return needles.right();
    }

    public boolean receiving() {
        return ReceiverContact.receiving(!ring.isEmpty(), heardNanos, syncNanos());
    }

    public volatile boolean subwooferLinked;

    public ClientAudioReceiver(BlockPos pos, OpusCodec.Decoder decoder) {
        this.receiverPos = pos;
        this.decoder = decoder;
        this.heardNanos = syncNanos();
    }

    public long getLowestSequence() {
        return ring.lowestSequence();
    }

    public long getReferencePlayhead() {
        long head = -1;
        for (StreamingSoundInstance stream : streams.values()) {
            if (stream.getJitterStream() != null) {
                long own = stream.getJitterStream().getNextSequenceToRead();
                if (own == -1) continue;
                long logical = own + stream.getJitterStream().getRealisedDelayFrames();
                if (logical > head) head = logical;
            }
        }
        if (head != -1) return head;
        return getCurrentPlayhead();
    }

    public long getCurrentPlayhead() {
        long head = -1;
        for (StreamingSoundInstance stream : streams.values()) {
            if (stream.getJitterStream() != null) {
                long sHead = stream.getJitterStream().getNextSequenceToRead();
                if (sHead > head) head = sHead;
            }
        }
        if (head != -1) return head;

        long lowest = getLowestSequence();
        if (lowest == -1) return -1;
        long highest = ring.highestSequence();
        if (highest == -1) return lowest;
        return Math.max(Math.max(lowest, resumeFloorSequence), highest - leadFrames + 1);
    }

    private long groupStartSequence(long lowest) {
        long highest = ring.highestSequence();
        if (highest == -1) return lowest;
        double designedExact = smoothedHead.currentFrameExact(syncNanos())
                - leadFrames + 1;
        long floor = Math.max(lowest, resumeFloorSequence);
        if (!Double.isNaN(designedExact)) {
            long anchor = startPhaseGrid.anchorFor(designedExact);
            if (anchor > highest) anchor = highest;
            return Math.max(floor, anchor);
        }
        return Math.max(floor, highest - leadFrames + 1);
    }

    public volatile Set<BlockPos> lastDispatchTargets = Set.of();

    public volatile long lastPacketNanos = 0L;

    // When the last packet came, on the receivers' clock, and the speakers it named (none for a party box's own sound).
    public volatile long heardNanos;
    public volatile List<BlockPos> heardFrom = List.of();
    // The member table revision whose speakers were last declared here.
    long declaredRevision = Long.MIN_VALUE;
    long wantedRevision = Long.MIN_VALUE;

    public volatile int leadFrames = StreamSyncState.PREROLL_FRAMES;

    public final SilenceTally silence = new SilenceTally();

    public volatile int latenessFrames;

    public final ArrivalLateness arrivalLateness =
            new ArrivalLateness();

    public volatile long resumeFloorSequence = -1;

    public volatile long lastEdgeStarvedNanos;

    public volatile long edgeStarvedSinceNanos;

    public void recordEdgeStarvation(long nanos) {
        if (nanos - lastEdgeStarvedNanos > 200_000_000L) {
            edgeStarvedSinceNanos = nanos;
        }
        lastEdgeStarvedNanos = nanos;
    }

    public long edgeStarvedMillis(long nanos) {
        if (lastEdgeStarvedNanos == 0L || nanos - lastEdgeStarvedNanos > 200_000_000L) return 0L;
        return (lastEdgeStarvedNanos - edgeStarvedSinceNanos) / 1_000_000L;
    }

    private final StartPhaseGrid startPhaseGrid =
            new StartPhaseGrid();

    public long getGroupStartSequence() {
        long lowest = getLowestSequence();
        if (lowest == -1) return -1;
        return groupStartSequence(lowest);
    }

    public double getAudibleSequence() {
        long now = System.nanoTime();
        long pumped = getReferencePlayhead();
        boolean pumpIsFill = false;
        for (StreamingSoundInstance stream : streams.values()) {
            JitterAudioStream jitter = stream.getJitterStream();
            if (jitter != null && jitter.getNextSequenceToRead() != -1) {
                pumpIsFill = true;
                break;
            }
        }
        DeviceClockSampler.DeviceTime device = DeviceClockSampler.current();
        heardPositions.clear();
        for (var entry : mixerObservations.entrySet()) {
            MixerObservation observation = entry.getValue();
            if (streams.get(entry.getKey()) != observation.stream()) continue;
            if (now - observation.sampledAtNanos() > MIXER_FRESH_NANOS) continue;
            long heardAt;
            if (observation.deviceClockNanos() != NO_DEVICE_CLOCK) {
                if (device == null) continue;
                heardAt = observation.deviceClockNanos() - device.heardOffsetNanos();
            } else {
                heardAt = observation.heardAtNanos();
            }
            heardPositions.add(observation.groupSample(), heardAt, observation.handedEndSample(), now);
        }
        double latencyFrames = device == null ? 0.0 : device.latencyNanos() / AudibleClock.NANOS_PER_FRAME;
        double audible = audibleClock.sample(now, new AudibleClock.Reading(pumped, pumpIsFill,
                heardPositions.medianSequence(), heardPositions.capSequence(), latencyFrames),
                Minecraft.getInstance().isPaused());
        return audible;
    }

    public double audibleSequenceThisFrame() {
        long frame = renderFrame;
        if (sampledFrame != frame) {
            sampledFrame = frame;
            sampledAudible = getAudibleSequence();
        }
        return sampledAudible;
    }

    public static void endRenderFrame() {
        renderFrame++;
        observePause();
    }

    public static long renderFrame() {
        return renderFrame;
    }

    private static long renderFrame;
    private long sampledFrame = -1;
    private double sampledAudible;

    public final SmoothedHead smoothedHead =
            new SmoothedHead();

    private static final HeldClock SYNC_CLOCK = new HeldClock();

    // Read on the game's thread every frame and tick: a pause no packet or sound read fell inside still holds.
    public static void observePause() {
        SYNC_CLOCK.observe(System.nanoTime(), Minecraft.getInstance().isPaused());
    }

    // The receivers' timing stands still while the game is paused, as their sound and their server do.
    public long syncNanos() {
        return SYNC_CLOCK.now(System.nanoTime());
    }

    public long syncMillis() {
        return syncNanos() / 1_000_000L;
    }

    public long getDesignedPosition() {
        long line = smoothedHead.currentFrame(syncNanos());
        if (line == -1) return -1;
        long designed = line - leadFrames + 1;
        long lowest = ring.lowestSequence();
        long highest = ring.highestSequence();
        if (highest != -1 && designed > highest) designed = highest;
        if (lowest != -1 && designed < lowest) designed = lowest;
        return designed;
    }

    public void addSequence(long sequence, byte[] stereoPcm, short[] surroundPcm, short[] monoPcm) {
        if (surroundPcm != null) effects.observe(surroundPcm, surroundPcm.length / SurroundDownmix.CHANNELS);
        else effects.reset();
        film = surroundPcm != null;
        smoothedHead.observe(sequence, syncNanos());
        ring.add(sequence, stereoPcm, surroundPcm, monoPcm);
        masters.record(sequence, masterGain());
    }

    // The master gain the sound heard at this position carries, as the scenes are told it.
    public float masterHeard(double heard) {
        return masters.at(heard, masterGain());
    }

    // The effects channel's share of the low end, measured as frames are decoded and read by the voice planner.
    public final EffectsShare effects = new EffectsShare(AcousticsData.current().playback().effectsShareSeconds(),
            AcousticsData.current().playback().effectsBandHz());

    // Whether the last frame decoded carried a film's six channels, read by the voice planner.
    public volatile boolean film;

    public volatile SurroundDownmix.Layout surroundLayout =
            SurroundDownmix.Layout.NONE;

    public void refreshSurroundLayout() {
        EnumSet<ChannelMode> modes = EnumSet.noneOf(ChannelMode.class);
        for (ClientSpeaker speaker : speakers.values()) {
            ChannelMode mode = speaker.channelMode();
            if (mode != null) modes.add(mode);
        }
        surroundLayout = SurroundDownmix.Layout.of(modes);
    }

    private OpusCodec.Decoder frontDecoder;
    private OpusCodec.Decoder centreDecoder;
    private OpusCodec.Decoder rearDecoder;

    private OpusCodec.Decoder monoDecoder;

    // Sees every packet the stereo decoder sees, in order: Opus decoders carry state from frame to frame.
    public short[] decodeMono(byte[] packet) {
        if (monoDecoder == null) monoDecoder = new OpusCodec.Decoder(1);
        return monoDecoder.decode(packet);
    }

    public void resetDecoders() {
        decoder.reset();
        if (monoDecoder != null) monoDecoder.reset();
        resetSurround();
    }

    public void resetSurround() {
        if (frontDecoder == null) return;
        frontDecoder.reset();
        centreDecoder.reset();
        rearDecoder.reset();
    }

    public short[] decodeSurround(AudioPacket.SurroundBlock block) {
        if (block == null) return null;
        if (frontDecoder == null) {
            frontDecoder = new OpusCodec.Decoder();
            centreDecoder = new OpusCodec.Decoder();
            rearDecoder = new OpusCodec.Decoder();
        }
        byte[] front = frontDecoder.decodeLittleEndian(block.flFr());
        byte[] centre = centreDecoder.decodeLittleEndian(block.clfe());
        byte[] rear = rearDecoder.decodeLittleEndian(block.slSr());
        if (front == null || centre == null || rear == null
                || front.length != centre.length || front.length != rear.length) {
            return null;
        }
        int samples = front.length / 4;
        ShortBuffer f = ByteBuffer.wrap(front).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        ShortBuffer c = ByteBuffer.wrap(centre).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        ShortBuffer r = ByteBuffer.wrap(rear).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        short[] six = new short[samples * 6];
        for (int s = 0; s < samples; s++) {
            six[s * 6] = f.get(s * 2);
            six[s * 6 + 1] = f.get(s * 2 + 1);
            six[s * 6 + 2] = c.get(s * 2);
            six[s * 6 + 3] = c.get(s * 2 + 1);
            six[s * 6 + 4] = r.get(s * 2);
            six[s * 6 + 5] = r.get(s * 2 + 1);
        }
        return six;
    }

    public volatile boolean destroyed;

    public synchronized void destroy() {
        destroyed = true;
        decoder.close();
        if (monoDecoder != null) monoDecoder.close();
        if (frontDecoder != null) {
            frontDecoder.close();
            centreDecoder.close();
            rearDecoder.close();
        }
        for (StreamingSoundInstance stream : streams.values()) {
            Minecraft.getInstance().execute(() -> {
                Minecraft.getInstance().getSoundManager().stop(stream);
            });
        }
        streams.clear();
        speakers.clear();
        for (SpeakerAnimation animation : animations.values()) animation.clear();
        animations.clear();
        deviceClockObservations.clear();
        mixerObservations.clear();
        ring.clear();
        effects.reset();
        timeline.clear();
        resumeFloorSequence = -1;
        smoothedHead.reset();
        startPhaseGrid.reset();
        audibleClock.reset();
        needles.startOver();
        masters.clear();
        renders.clear();
    }
}
