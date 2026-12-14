package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.ConfigurationRender;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.TraceBuffer;
import com.nachtraben.soundstage.core.VisibleMotionFilter;
import com.nachtraben.soundstage.core.acoustics.AcousticsPlanner;
import com.nachtraben.soundstage.core.acoustics.Aim;
import com.nachtraben.soundstage.core.acoustics.BandEq;
import com.nachtraben.soundstage.core.acoustics.SourceProperties;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.Volume;
import com.nachtraben.soundstage.audio.PortableAudio;
import com.nachtraben.soundstage.network.SpeakerSettingsS2CPacket;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import net.minecraft.core.BlockPos;

import java.util.function.LongFunction;

// A speaker the server declared for a receiver, voiced or not: what it plays and how it moves.
public final class ClientSpeaker {

    static final long NOT_WITHHELD = Long.MIN_VALUE;

    private final BlockPos pos;
    private final ClientAudioReceiver receiver;

    private volatile SpeakerAcoustics acoustics;
    private volatile int trimPercent = 100;
    private volatile ChannelMode channelMode = ChannelMode.MONO;
    private volatile int delayFrames;
    private volatile long withheldAt = NOT_WITHHELD;

    // Where it sounds from and points, as the server declared it, whatever this game has loaded.
    private volatile SpeakerSettingsS2CPacket.Speaker placedBy;
    private volatile double offsetX;
    private volatile double offsetY;
    private volatile double offsetZ;
    private volatile float dirX;
    private volatile float dirY;
    private volatile float dirZ = -1.0f;
    private volatile int hang = 1;
    private volatile int acousticPlacement = Placement.UNMEASURED;

    // The main thread's planner state for this speaker, and what the last plan left for its voice.
    final AcousticsPlanner.Speaker plan = new AcousticsPlanner.Speaker();
    private volatile float plannedVolume = 1.0f;
    private volatile float plannedExcessGain = 1.0f;
    private volatile SourceProperties plannedProperties;
    private volatile float plannedAirMetres;
    private volatile BandEq.Target plannedEq = BandEq.Target.FLAT;
    private volatile BandEq.Target plannedHold = BandEq.Target.FLAT;
    private float carrierYaw = Float.NaN;

    private final LongFunction<float[]> renderedSource = this::renderedAt;

    ClientSpeaker(BlockPos pos, ClientAudioReceiver receiver) {
        this.pos = pos;
        this.receiver = receiver;
    }

    public BlockPos pos() {
        return pos;
    }

    private String soundPhysicsName;

    // Made once, on the first tick Sound Physics Perfected's blacklist has an entry.
    String soundPhysicsName() {
        String name = soundPhysicsName;
        if (name == null) soundPhysicsName = name = PerfectedBlacklist.instanceName(pos);
        return name;
    }

    // Null until the server names its kind; a speaker without one is neither voiced nor animated.
    public SpeakerAcoustics acoustics() {
        return acoustics;
    }

    void applyAcoustics(SpeakerAcoustics declared) {
        if (declared != null) this.acoustics = declared;
    }

    void setTrimPercent(int percent) {
        this.trimPercent = Math.max(0, Math.min(100, percent));
    }

    public float gain() {
        return trimPercent / 100.0f;
    }

    public ChannelMode channelMode() {
        return channelMode;
    }

    public int delayFrames() {
        return delayFrames;
    }

    // On the main thread: the channel and delay the speaker settings carry, which the audio packets do not.
    void applyDeclared() {
        SpeakerSettingsS2CPacket.Speaker declared = AudioDecoder.declared(pos);
        if (declared == null) return;
        this.channelMode = declared.channel();
        this.delayFrames = declared.delayFrames();
        if (declared != placedBy) place(declared);
    }

    private void place(SpeakerSettingsS2CPacket.Speaker declared) {
        float steps = SpeakerSettingsS2CPacket.Speaker.DOCK_STEPS_PER_BLOCK;
        offsetX = declared.dockX() / steps;
        offsetY = declared.dockY() / steps;
        offsetZ = declared.dockZ() / steps;
        dirX = Aim.dirX(declared.yawStep(), declared.pitchStep());
        dirY = Aim.dirY(declared.pitchStep());
        dirZ = Aim.dirZ(declared.yawStep(), declared.pitchStep());
        hang = declared.hang();
        acousticPlacement = declared.placement();
        placedBy = declared;
    }

    public double soundX() {
        return pos.getX() + 0.5 + offsetX;
    }

    public double soundY() {
        return pos.getY() + 0.5 + offsetY;
    }

    public double soundZ() {
        return pos.getZ() + 0.5 + offsetZ;
    }

    public float dirX() {
        return dirX;
    }

    public float dirY() {
        return dirY;
    }

    public float dirZ() {
        return dirZ;
    }

    public int hang() {
        return hang;
    }

    // The main thread, before the planner runs: this tick's place, kind, gain and receiver.
    AcousticsPlanner.Speaker preparePlan(int receiverIndex) {
        AcousticsPlanner.Speaker p = plan;
        p.receiver = receiverIndex;
        p.identify(acoustics, trimPercent, channelMode, delayFrames, acousticPlacement);
        p.hang = hang;
        AudioDecoder.Carrier carrier = PortableAudio.isVirtualPos(pos) ? AudioDecoder.carrier(pos) : null;
        if (carrier == null) {
            p.x = soundX();
            p.y = soundY();
            p.z = soundZ();
            p.dirX = dirX;
            p.dirY = dirY;
            p.dirZ = dirZ;
            p.pocket = false;
            carrierYaw = Float.NaN;
            return p;
        }
        p.x = carrier.x();
        p.y = carrier.y();
        p.z = carrier.z();
        p.pocket = !carrier.heldInHand();
        float yaw = carrier.yaw();
        if (yaw != carrierYaw) {
            carrierYaw = yaw;
            double yawRad = Math.toRadians(yaw);
            p.dirX = (float) -Math.sin(yawRad);
            p.dirY = 0.0f;
            p.dirZ = (float) Math.cos(yawRad);
        }
        return p;
    }

    // The main thread, after the voice budget: what its voice plays at next tick.
    void takePlan(AcousticsData model) {
        plannedVolume = plan.volume * model.voices().fadeGain(plan);
        plannedExcessGain = plan.excessGain;
        plannedProperties = plan.properties;
        plannedAirMetres = plan.airMetres;
        plannedEq = plan.eq;
        plannedHold = plan.hold;
    }

    public float plannedVolume() {
        return plannedVolume;
    }

    public float plannedExcessGain() {
        return plannedExcessGain;
    }

    public SourceProperties plannedProperties() {
        return plannedProperties;
    }

    // Its band shape here, which its voice's stream applies to its own samples; silent when every band has faded.
    public BandEq.Target plannedEq() {
        return plannedEq;
    }

    // The air between it and this listener, which its voice's stream filters its own samples by.
    public float plannedAirMetres() {
        return plannedAirMetres;
    }

    // The engine had no streaming slot at this release count; it is offered one again once a slot is released.
    void withhold(long slotsReleased) {
        withheldAt = slotsReleased;
    }

    void voiced() {
        withheldAt = NOT_WITHHELD;
    }

    boolean mayVoice(long slotsReleased) {
        return withheldAt != slotsReleased;
    }

    // The last ones built, handed out again while the settings match; a record is safe to share between threads.
    private SpeakerAnimation.Key heldKey;
    private ConfigurationRender.Config heldConfig;

    public SpeakerAnimation.Key animationKey() {
        SpeakerAnimation.Key key = SpeakerAnimation.Key.of(heldKey, channelMode, acoustics, gain(),
                receiver.subwooferLinked, receiver.crossoverHz, receiver.surroundLayout, plannedHold);
        heldKey = key;
        return key;
    }

    public ConfigurationRender.Config renderConfig() {
        ConfigurationRender.Config config = ConfigurationRender.Config.of(heldConfig, channelMode, acoustics,
                receiver.subwooferLinked, receiver.crossoverHz, receiver.surroundLayout);
        heldConfig = config;
        return config;
    }

    float[] renderedAt(long sequence) {
        return receiver.renderFor(renderConfig()).at(sequence, receiver.frames);
    }

    private SpeakerAnimation animation() {
        return receiver.animationFor(animationKey());
    }

    // Its voice's measured place when it has one; otherwise the group's heard position less its declared delay.
    private double ownTimeline(double groupSequence) {
        if (acoustics == null) return Double.NaN;
        StreamingSoundInstance voice = receiver.streams.get(pos);
        JitterAudioStream stream = voice == null ? null : voice.getJitterStream();
        if (stream == null) return groupSequence - delayFrames;
        double own = receiver.ownSequenceAt(voice, groupSequence);
        if (own != ClientAudioReceiver.NO_OWN_SEQUENCE) return own;
        return groupSequence - stream.getRealisedDelayFrames();
    }

    public static final int MOTION_FRONT = 0;
    public static final int MOTION_REAR = 1;
    public static final int MOTION_RADIATOR = 2;
    public static final int MOTION_VALUES = 3;

    // Its cones' travel this frame, each a share of Xmax at the speaker's drive: the front, a cardioid rear (the front
    // inverted, rearDelay frames earlier) and a passive radiator, from one timeline lookup per frame.
    public void visibleMotion(double sequence, double framesPerSecond, double rearDelay, float[] out) {
        out[MOTION_FRONT] = 0f;
        out[MOTION_REAR] = 0f;
        out[MOTION_RADIATOR] = 0f;
        double own = ownTimeline(sequence);
        if (Double.isNaN(own)) return;
        SpeakerAnimation animation = animation();
        animation.animateThrough((long) Math.floor(own) + 1, VisibleMotionFilter.LOOKAHEAD_FRAMES,
                renderedSource, OpusCodec.SAMPLE_RATE);
        float drive = coneDrive();
        if (drive == 0f) return;
        TraceBuffer front = animation.excursionTrace();
        out[MOTION_FRONT] = drive * VisibleMotionFilter.excursion(front, own, framesPerSecond);
        if (rearDelay > 0.0) {
            out[MOTION_REAR] = -drive * VisibleMotionFilter.excursion(front, own - rearDelay, framesPerSecond);
        }
        TraceBuffer radiator = animation.radiatorTrace();
        if (radiator != null) {
            out[MOTION_RADIATOR] = drive * VisibleMotionFilter.excursion(radiator, own, framesPerSecond);
        }
    }

    // The stream already carries the receiver's master as played; its
    // trim and a subwoofer's level drive its cones past it.
    private float coneDrive() {
        float master = receiver.masterGain();
        if (!(master > 0f) || trimPercent <= 0 || acoustics == null) return 0f;
        AcousticsData data = AcousticsData.current();
        double masterDb = 20.0 * Math.log10(master);
        double extraDb = data.kinds().of(acoustics).refBand() == 0 ? data.subLevelDb() : 0.0;
        double gainDb = data.levels().driveDb(masterDb, Volume.trimDb(trimPercent / 100.0), extraDb) - masterDb;
        return (float) Math.pow(10.0, gainDb / 20.0);
    }

    public float sampleLevel(double sequence) {
        double own = ownTimeline(sequence);
        return Double.isNaN(own) ? 0f : levelAnimatedThrough(own).sampleLevel(own);
    }

    public float peakLevel(double sequence, int framesBack) {
        double own = ownTimeline(sequence);
        return Double.isNaN(own) ? 0f : levelAnimatedThrough(own).peakLevel(own, framesBack);
    }

    private SpeakerAnimation levelAnimatedThrough(double ownSequence) {
        SpeakerAnimation animation = animation();
        animation.animateLevelThrough((long) Math.floor(ownSequence) + 1, renderedSource, OpusCodec.SAMPLE_RATE);
        return animation;
    }
}
