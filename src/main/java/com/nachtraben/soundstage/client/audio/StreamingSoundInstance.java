package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.audio.PortableAudio;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.acoustics.BandEq;
import com.nachtraben.soundstage.core.acoustics.VoiceProperties;
import dev.armadeus.armalib.audio.client.StreamSoundInstance;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

public class StreamingSoundInstance extends StreamSoundInstance {

    @Getter
    private final BlockPos pos;
    @Getter
    private final BlockPos receiverPos;

    static final SoundInstance.Attenuation SPEAKER_ATTENUATION = SoundInstance.Attenuation.LINEAR;

    private static final Method BRIDGE_FACTORY = resolveBridgeFactory();

    // Reached by name only: a LinkageError means Resonance is absent, which is the normal case.
    private static Method resolveBridgeFactory() {
        try {
            Class<?> bridge = Class.forName(
                    "com.nachtraben.soundstage.client.audio.resonance.ResonanceStreamingSoundInstance");
            return bridge.getMethod("create", ClientSpeaker.class, ClientAudioReceiver.class);
        } catch (LinkageError | ReflectiveOperationException e) {
            LoggerFactory.getLogger("Soundstage").info(
                    "Resonance's directional-sound bridge is unavailable ({}); "
                            + "speakers will play without directional sound", e.toString());
            return null;
        }
    }

    public static StreamingSoundInstance create(ClientSpeaker speaker, ClientAudioReceiver receiver) {
        Method factory = BRIDGE_FACTORY;
        if (factory != null) {
            try {
                return (StreamingSoundInstance) factory.invoke(null, speaker, receiver);
            } catch (LinkageError | ReflectiveOperationException e) {
                LoggerFactory.getLogger("Soundstage").warn(
                        "Resonance's directional-sound bridge failed to build a stream; "
                                + "falling back to a plain stream", e);
            }
        }
        return initialize(new StreamingSoundInstance(speaker.pos(), receiver.receiverPos), speaker, receiver);
    }

    protected static StreamingSoundInstance initialize(
            StreamingSoundInstance stream, ClientSpeaker speaker, ClientAudioReceiver receiver) {
        stream.owner = receiver;
        stream.speaker = speaker;
        stream.lastPacketTime = receiver.syncMillis();
        return stream;
    }

    // One sound id per speaker position.
    static String soundPath(BlockPos pos) {
        return "live_stream_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ();
    }

    protected StreamingSoundInstance(BlockPos pos, BlockPos receiverPos) {
        super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID,
                soundPath(pos))), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.pos = pos;
        this.receiverPos = receiverPos;
        AudioDecoder.Carrier initialCarrier = PortableAudio.isVirtualPos(pos) ? AudioDecoder.carrier(pos) : null;
        if (initialCarrier != null) {
            this.x = initialCarrier.x();
            this.y = initialCarrier.y();
            this.z = initialCarrier.z();
        } else {
            this.x = pos.getX() + 0.5;
            this.y = pos.getY() + 0.5;
            this.z = pos.getZ() + 0.5;
        }
        this.looping = false;
        this.delay = 0;
        this.volume = 1.0f;
        this.attenuation = SPEAKER_ATTENUATION;
    }

    private volatile ClientAudioReceiver owner;
    private static final float MIN_GAIN = 1.0e-4f;

    // What this voice plays, its channel, delay, kind and trim; the voice adds where and when the engine plays it.
    @Getter
    private volatile ClientSpeaker speaker;

    // The source's own properties, planned each tick and written by the sound thread when they change.
    private final VoiceProperties properties = new VoiceProperties();

    public VoiceProperties properties() {
        return properties;
    }

    // Whether this voice writes its source's cone: not where another mod shapes the sound's direction itself.
    public boolean ownsCone() {
        return true;
    }

    // The game's own falloff until the first write replaces it, so it reaches as far as the speaker does.
    private int attenuationBlocks() {
        double reach = speaker.plan.reachBlocks;
        return reach > 0.0 ? (int) Math.ceil(reach) : AudioDecoder.reachCap(receiverPos);
    }

    @Override
    public @NotNull WeighedSoundEvents resolve(@NotNull SoundManager soundManager) {
        ResourceLocation soundLoc = ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "live_stream");
        int attenuation = attenuationBlocks();
        this.sound = new Sound(
            //? if >=1.21 {
            soundLoc,
            //?} else {
            /*soundLoc.toString(),
            *///?}
            ConstantFloat.of(1.0f),
            ConstantFloat.of(1.0f),
            1,
            Sound.Type.SOUND_EVENT,
            true,
            false,
            attenuation
        );

        WeighedSoundEvents events = new WeighedSoundEvents(soundLoc, null);
        events.addSound(this.sound);
        return events;
    }

    @Getter
    private volatile boolean isPendingStart = true;

    //? if >=1.21.11 {
    /*@Override
    public boolean canStartSilent() {
        return true;
    }
    *///?}

    private volatile boolean channelOpen;

    public boolean isChannelOpen() { return channelOpen; }

    void markChannelClosed() { channelOpen = false; }

    @Getter
    private volatile JitterAudioStream jitterStream = null;

    @Getter @lombok.Setter
    private volatile boolean needsRestart = false;

    @Getter @lombok.Setter
    private volatile boolean alignToPlayingGroup = false;

    @Getter @lombok.Setter
    private volatile GroupStartClock groupStart = null;

    @Override
    protected @NotNull CompletableFuture<AudioStream> openStream(@NotNull SoundBufferLibrary soundBuffers,
            @NotNull Sound sound, boolean looping) {
        isPendingStart = false;
        if (withheld && !owner.rejoin(this)) {
            // Its speaker has another voice: this one ends on its first read instead of doubling the sound.
            refused = true;
            stop();
            return CompletableFuture.completedFuture(new JitterAudioStream(this));
        }
        withheld = false;
        channelOpen = true;
        speaker.voiced();
        jitterStream = new JitterAudioStream(this);
        return CompletableFuture.completedFuture(jitterStream);
    }

    private volatile boolean withheld;

    @Getter
    private volatile boolean refused;

    void markWithheld() {
        withheld = true;
    }

    @Getter @lombok.Setter
    private volatile long startAnchorSequence = -1;

    @Getter
    private volatile long lastPacketTime;

    public void notifyPacketReceived(long syncMillis) {
        lastPacketTime = syncMillis;
    }

    public SpeakerAcoustics getAcoustics() {
        SpeakerAcoustics acoustics = speaker.acoustics();
        return acoustics != null ? acoustics : SpeakerAcoustics.MAIN;
    }

    public ChannelMode getChannelMode() {
        return speaker.channelMode();
    }

    public int getDelayFrames() {
        return speaker.delayFrames();
    }

    float airMetres() {
        return speaker.plannedAirMetres();
    }

    BandEq.Target eqTarget() {
        return speaker.plannedEq();
    }

    float excessGain() {
        return speaker.plannedExcessGain();
    }

    float[] renderedAt(long sequence) {
        return speaker.renderedAt(sequence);
    }

    public record FacingVector(double x, double y, double z) {
        static final FacingVector DEFAULT = new FacingVector(0.0, 0.0, -1.0);
    }

    private volatile FacingVector facing = FacingVector.DEFAULT;
    private volatile boolean carriedInPocket = false;

    protected FacingVector facingSnapshot() {
        return facing;
    }

    protected boolean isCarriedInPocket() {
        return carriedInPocket;
    }

    @Override
    public void tick() {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        followDeclared();
    }

    // The main thread, also just before the engine starts the stream: its first reads take the speaker's channel and
    // delay, which the speaker settings carry and the audio packets do not.
    public void followDeclared() {
        speaker.applyDeclared();
        if (properties.offer(speaker.plannedProperties()) == VoiceProperties.Offer.RESTART) needsRestart = true;
        // The engine stops a voice whose volume reaches 0 on some versions, so the source keeps a floor; a voice that
        // has faded is silent all the same, as its stream writes zeros.
        this.volume = Math.max(MIN_GAIN, speaker.plannedVolume());
        if (followCarrier()) return;
        this.x = speaker.soundX();
        this.y = speaker.soundY();
        this.z = speaker.soundZ();
        this.carriedInPocket = false;
        FacingVector held = facing;
        float dx = speaker.dirX(), dy = speaker.dirY(), dz = speaker.dirZ();
        if (held.x() != dx || held.y() != dy || held.z() != dz) this.facing = new FacingVector(dx, dy, dz);
    }

    private float facingYaw = Float.NaN;

    private boolean followCarrier() {
        if (!PortableAudio.isVirtualPos(pos)) return false;
        AudioDecoder.Carrier carrier = AudioDecoder.carrier(pos);
        if (carrier == null) return true;
        double cx = carrier.x();
        double cy = carrier.y();
        double cz = carrier.z();
        float yaw = carrier.yaw();
        boolean held = carrier.heldInHand();
        speaker.applyAcoustics(SpeakerAcoustics.PORTABLE_MINI);
        this.x = cx;
        this.y = cy;
        this.z = cz;
        this.carriedInPocket = !held;
        if (yaw != facingYaw) {
            facingYaw = yaw;
            float yawRad = (float) Math.toRadians(yaw);
            this.facing = new FacingVector(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
        }
        return true;
    }

}
