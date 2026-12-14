package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.DeviceClockMap;
import com.nachtraben.soundstage.core.HandedFrameMap;
import com.nachtraben.soundstage.core.HeldFrame;
import com.nachtraben.soundstage.core.PauseFade;
import com.nachtraben.soundstage.core.PcmHandoff;
import com.nachtraben.soundstage.core.ScheduledStart;
import com.nachtraben.soundstage.core.SpeakerOutput;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.nachtraben.soundstage.core.video.StallLog;
import net.minecraft.client.sounds.AudioStream;
import com.nachtraben.soundstage.core.acoustics.SourceProperties;
import com.nachtraben.soundstage.core.acoustics.StreamFilters;
import com.nachtraben.soundstage.engine.EngineCaps;
import com.nachtraben.soundstage.engine.SourceWriter;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.SOFTDeviceClock;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.OptionalDouble;
import javax.sound.sampled.AudioFormat;
//? if >=1.20.5 {
import org.lwjgl.openal.SOFTSourceStartDelay;
//?}

public class JitterAudioStream implements AudioStream {

    private static final long MIN_JOIN_START_LEAD_NANOS = 100_000_000L;
    private long lastReadNanos;

    // Each answer is the running engine's, read at its start, so a restart on another device answers anew.
    public static boolean startsByDeviceClock() {
        return startsByDeviceClock(SpeakerFormat.caps());
    }

    public static boolean readsDeviceClock() {
        EngineCaps caps = SpeakerFormat.caps();
        return caps != null && caps.clock().sourceLatency() && caps.clock().deviceClock();
    }

    public static boolean readsSourceLatency() {
        EngineCaps caps = SpeakerFormat.caps();
        return caps != null && caps.clock().sourceLatency();
    }

    // Whether this engine can start a voice in step with a playing group at all; false on 1.20.1.
    static boolean startsByDeviceClock(EngineCaps caps) {
        //? if >=1.20.5 {
        return caps != null && caps.clock().sourceLatency() && caps.clock().deviceClock() && caps.clock().startDelay();
        //?} else {
        /*return false;
        *///?}
    }

    // Two of the device's mixing periods, so a start scheduled now never falls inside the period being mixed.
    static long joinStartLeadNanos(EngineCaps caps) {
        int refresh = caps == null ? 0 : caps.clock().refreshHz();
        return refresh > 0 ? Math.max(MIN_JOIN_START_LEAD_NANOS, 2_000_000_000L / refresh) : MIN_JOIN_START_LEAD_NANOS;
    }

    public static boolean canAlignJoin(ClientAudioReceiver receiver) {
        return startsByDeviceClock() && receiver.hasDeviceClockReference();
    }

    private final StreamSyncState sync = new StreamSyncState();

    private final StreamingSoundInstance soundInstance;
    private final PcmHandoff handoff;
    private final AudioFormat format;


    public long getNextSequenceToRead() {
        return sync.nextSequence();
    }

    public int getRealisedDelayFrames() {
        return sync.realisedDelayFrames();
    }

    public JitterAudioStream(StreamingSoundInstance soundInstance) {
        this.soundInstance = soundInstance;
        this.handoff = SpeakerFormat.handoff();
        this.format = SpeakerFormat.audioFormat(handoff);
        this.readBuffer = handoff.newReadBuffer();
        this.held = new HeldFrame(handedFrames, handoff);
    }

    @Override
    public AudioFormat getFormat() {
        return format;
    }

    // At the edge, return nothing while the engine holds this much past its playing buffer; padding spent the cushion.
    private static final long EDGE_HOLD_MIN_QUEUED_SAMPLES = 5L * AudibleClock.FRAME_SAMPLES;

    private volatile int boundSource = -1;

    public void bindSource(int source) {
        boundSource = source;
        writeProperties(source);
        EngineCaps caps = SpeakerFormat.caps();
        if (caps != null) SourceWriter.noAirAbsorption(source, caps);
    }

    // Inside the engine's own play, after any mod hooked at its start has written the source.
    public void starting(int source) {
        EngineCaps caps = SpeakerFormat.caps();
        if (caps != null) SourceWriter.noAirAbsorption(source, caps);
    }

    // Each stream update: Sound Physics Remastered turns the engine's air absorption on whenever it evaluates a
    // source, its own updates of moving sounds included.
    public void followEnvironment(int source) {
        if (!SoundPhysicsMods.REMASTERED) return;
        EngineCaps caps = SpeakerFormat.caps();
        if (caps != null) SourceWriter.noAirAbsorption(source, caps);
    }

    // The sound thread's: what the source holds of what this mod writes, and the record last written to it.
    private SourceProperties written;

    // At bind and on each stream update: a native call only when the voice's planned record has changed.
    public void writeProperties(int source) {
        EngineCaps caps = SpeakerFormat.caps();
        if (caps == null) return;
        SourceProperties next = soundInstance.properties().take();
        if (next == null) return;
        written = SourceWriter.write(source, next, written, caps, soundInstance.ownsCone());
    }

    // One call for every speaker of the receiver: the mixer applies it to all of them in the same update.
    public void pauseWithGroup(int source) {
        AL10.alSourcePausev(groupSources(source, AL10.AL_PLAYING));
    }

    // Each speaker first moves past what the engine faded out at the pause (a whole mix, 20 ms, on 1.20.1's engine), so
    // the sound carries on where it went quiet instead of playing that again, and the group keeps its timeline.
    public void resumeWithGroup(int source) {
        int[] sources = groupSources(source, AL10.AL_PAUSED);
        EngineCaps caps = SpeakerFormat.caps();
        int faded = caps == null ? 0 : PauseFade.sourceSamples(caps.clock().pauseFadeNanos(), format.getSampleRate());
        if (faded > 0) {
            for (int paused : sources) {
                AL10.alSourcei(paused, AL11.AL_SAMPLE_OFFSET, AL10.alGetSourcei(paused, AL11.AL_SAMPLE_OFFSET) + faded);
            }
            // One past the queued sound is refused and leaves that speaker where it was; read here, not by the game.
            AL10.alGetError();
        }
        AL10.alSourcePlayv(sources);
    }

    private int[] groupSources(int own, int state) {
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        int[] sources = new int[1 + (receiver == null ? 0 : receiver.streams.size())];
        int count = 0;
        sources[count++] = own;
        if (receiver != null) {
            for (StreamingSoundInstance sibling : receiver.streams.values()) {
                JitterAudioStream stream = sibling.getJitterStream();
                if (stream == null || stream == this || !sibling.isChannelOpen() || count == sources.length) continue;
                int source = stream.boundSource;
                if (source != -1 && source != own && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == state) {
                    sources[count++] = source;
                }
            }
        }
        return Arrays.copyOf(sources, count);
    }

    public void silence() {
        int source = boundSource;
        if (source == -1) return;
        AL10.alSourceStop(source);
        int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
        if (queued > 0) {
            int[] buffers = new int[queued];
            AL10.alSourceUnqueueBuffers(source, buffers);
            AL10.alDeleteBuffers(buffers);
        }
        // Read here, or the game's next check takes an error of these calls for its own.
        AL10.alGetError();
    }

    @Override
    public ByteBuffer read(int size) throws IOException {
        if (QuietExit.closing() || soundInstance.isRefused()) return null;
        ByteBuffer out = fill(size);
        // Every path above writes only this stream's own buffer, so its samples are filtered here, once each.
        if (out == readBuffer) {
            filters.process(out, handoff, soundInstance.eqTarget(), soundInstance.excessGain(),
                    soundInstance.airMetres());
        }
        if (out != null && !handedFrames.handed(handoff.samples(out)) && !renderMeasureBroken) {
            markMirrorBroken();
            LoggerFactory.getLogger("Soundstage").warn(
                    "a speaker handed its engine a buffer its frame map does not describe; "
                            + "its mixer position is no longer published");
        }
        return out;
    }

    private static final ByteBuffer NOTHING = ByteBuffer.allocateDirect(0);

    // The engine copies each read into its own buffer before asking again, so one direct buffer serves every read.
    private final ByteBuffer readBuffer;

    private ByteBuffer fill(int size) {
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        if (receiver == null) {
            return NOTHING;
        }

        boolean firstPump = sync.nextSequence() == -1;
        long groupStartSeq = soundInstance.getStartAnchorSequence();
        long ringLow = receiver.getLowestSequence();
        if (groupStartSeq == -1 || (ringLow != -1 && groupStartSeq < ringLow)) {
            groupStartSeq = receiver.getGroupStartSequence();
        }
        if (firstPump && soundInstance.isAlignToPlayingGroup()) {
            long measured = measuredJoinAnchor(receiver, ringLow, receiver.ring.highestSequence());
            if (measured != -1) groupStartSeq = measured;
        }
        final int delayFrames = soundInstance.getDelayFrames();
        long designed = receiver.getDesignedPosition();
        long nowMillis = receiver.syncMillis();
        sync.beginPump(designed != -1 ? designed : receiver.getReferencePlayhead(), groupStartSeq,
                ringLow, receiver.ring.highestSequence(),
                delayFrames, receiver.latenessFrames, nowMillis);
        if (sync.fellOffRingCount() != seenFloorClamps) {
            seenFloorClamps = sync.fellOffRingCount();
            soundInstance.setNeedsRestart(true);
        }

        ByteBuffer result = handoff.window(readBuffer, size);

        long startSeq = sync.nextSequence();
        long readAt = System.nanoTime();
        long sinceRead = (readAt - lastReadNanos) / 1_000_000L;
        if (lastReadNanos != 0L && firstEmittedSeq != -1 && sinceRead >= StallLog.MIN_MILLIS) {
            StallLog.note("client sound engine between reads",
                    "receiver " + soundInstance.getReceiverPos().toShortString(), "stream frame " + startSeq,
                    sinceRead);
        }
        lastReadNanos = readAt;
        int renderedThisRead = 0;
        int padded = 0;
        int paddedLate = 0;

        while (result.hasRemaining()) {
            long lineBeforeSilence = sync.nextSequence() + sync.realisedDelayFrames();
            if (sync.consumeSilenceFrame()) {
                handoff.silence(Math.min(AudibleClock.FRAME_SAMPLES, handoff.samples(result)), result);
                handedFrames.produceFiller(lineBeforeSilence, true);
                continue;
            }

            long wanted = sync.nextSequence();
            byte[] stereoPcm = receiver.ring.get(wanted);
            if (stereoPcm != null) {
                held.take(renderedFrame(stereoPcm, wanted), wanted, wanted + sync.realisedDelayFrames(), result);
                renderedThisRead++;

                sync.frameConsumed(nowMillis);
            } else if (result.position() == 0
                    && StreamSyncState.notYetProduced(wanted, receiver.ring.highestSequence())
                    && queuedBeyondPlayingBuffer() >= EDGE_HOLD_MIN_QUEUED_SAMPLES) {
                break;
            } else if (StreamSyncState.notYetProduced(wanted, receiver.ring.highestSequence())
                    && (result.position() > 0 || held.holding())) {
                if (result.position() == 0) {
                    if (renderedThisRead > 0) {
                        held.handPlain(result);
                    } else {
                        held.handFadingOut(result);
                        receiver.silence.dropout(soundInstance.getPos(), System.nanoTime());
                    }
                }
                break;
            } else {
                long now = nowMillis;

                long resyncDesigned = receiver.getDesignedPosition();
                long resyncTarget = resyncDesigned == -1
                        ? -1
                        : resyncDesigned - delayFrames;
                if (sync.frameMissing(now, soundInstance.getLastPacketTime(), resyncTarget,
                        StreamSyncState.END_OF_STREAM_MILLIS + receiver.leadFrames * AudibleClock.FRAME_MILLIS)
                        == StreamSyncState.Gap.END_OF_STREAM) {
                    if (result.position() == 0) {
                        return held.handTail(result) ? result.flip() : NOTHING;
                    }
                    break;
                }

                if (StreamSyncState.notYetProduced(wanted, receiver.ring.highestSequence())) {
                    receiver.recordEdgeStarvation(receiver.syncNanos());
                }
                long lineBeforePad = sync.nextSequence() + sync.realisedDelayFrames();
                boolean slotConsumed = sync.padConsumesSlot(now, soundInstance.getLastPacketTime());
                padded++;
                if (slotConsumed) paddedLate++;
                handoff.silence(AudibleClock.FRAME_SAMPLES, result);
                handedFrames.produceFiller(lineBeforePad, slotConsumed);
            }
        }


        if (padded > 0 && firstEmittedSeq != -1) {
            receiver.silence.silence(soundInstance.getPos(), (padded - paddedLate) * AudibleClock.FRAME_MILLIS,
                    paddedLate * AudibleClock.FRAME_MILLIS, System.nanoTime());
        }
        result.flip();
        if (firstEmittedSeq == -1 && result.remaining() > 0) {
            firstEmittedSeq = startSeq;
        }
        framesHanded += handoff.samples(result) / AudibleClock.FRAME_SAMPLES;
        return result;
    }

    private float[] renderedFrame(byte[] stereoPcm, long sequence) {
        float[] mono = soundInstance.renderedAt(sequence);
        if (mono != null) return mono;
        int samples = stereoPcm.length / SpeakerOutput.BYTES_PER_STEREO_SAMPLE;
        // The held frame and the hand-off only read a frame, so one silent frame serves every missing render.
        if (silentFrame.length != samples) silentFrame = new float[samples];
        return silentFrame;
    }

    private float[] silentFrame = new float[0];

    private long framesHanded;


    private long seenFloorClamps;

    private volatile long firstEmittedSeq = -1;

    private static final int JOIN_ANCHOR_MARGIN_FRAMES = 2;

    private long measuredJoinAnchor(ClientAudioReceiver receiver, long ringLow, long ringHigh) {
        if (!startsByDeviceClock()) return -1;
        long context = ALC10.alcGetCurrentContext();
        long device = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        if (device == 0L) return -1;
        long now = SOFTDeviceClock.alcGetInteger64vSOFT(device, SOFTDeviceClock.ALC_DEVICE_CLOCK_SOFT);
        OptionalDouble groupSample = receiver.groupSampleAt(now, soundInstance.getPos());
        if (groupSample.isEmpty()) return -1;
        long anchor = (long) Math.floor(groupSample.getAsDouble() / AudibleClock.FRAME_SAMPLES)
                - JOIN_ANCHOR_MARGIN_FRAMES;
        if (ringHigh != -1) anchor = Math.min(anchor, ringHigh);
        if (ringLow != -1) anchor = Math.max(anchor, ringLow);
        return anchor;
    }

    public boolean playAlignedToGroup(int source) {
        if (!startsByDeviceClock()
                || !soundInstance.isAlignToPlayingGroup() || firstEmittedSeq == -1) {
            return false;
        }
        return joinGroup(source);
    }

    // Starts a start lead from now, seeked in its own queue to where the playing group will be then.
    private boolean joinGroup(int source) {
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        if (receiver == null) return false;
        long context = ALC10.alcGetCurrentContext();
        long device = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        if (device == 0L) return false;

        long startClock = SOFTDeviceClock.alcGetInteger64vSOFT(
                device, SOFTDeviceClock.ALC_DEVICE_CLOCK_SOFT) + joinStartLeadNanos(SpeakerFormat.caps());
        OptionalDouble groupSample = receiver.groupSampleAt(startClock, soundInstance.getPos());
        if (groupSample.isEmpty()) {
            restartGroupAfterFailedJoin(receiver);
            return false;
        }

        double seek = handedFrames.queueOffsetOf(groupSample.getAsDouble());
        long skipSamples = Double.isNaN(seek) ? -1L : Math.round(seek);
        long maximumSkip = Math.max(0L, (framesHanded - 1) * AudibleClock.FRAME_SAMPLES);
        if (skipSamples < 0L || skipSamples > maximumSkip || skipSamples > Integer.MAX_VALUE) {
            restartGroupAfterFailedJoin(receiver);
            return false;
        }

        AL10.alSourcei(source, AL11.AL_SAMPLE_OFFSET, (int) skipSamples);
        playAt(source, startClock, skipSamples, receiver);
        return true;
    }

    // One device time for the whole group: one play call each could fall either side of a mixer update.
    public boolean playAtGroupStart(int source) {
        GroupStartClock group = soundInstance.getGroupStart();
        if (group == null) return false;
        if (!startsByDeviceClock()) return holdForGroup(group, source);
        long context = ALC10.alcGetCurrentContext();
        long device = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        if (device == 0L) return false;
        long now = SOFTDeviceClock.alcGetInteger64vSOFT(device, SOFTDeviceClock.ALC_DEVICE_CLOCK_SOFT);
        long start = group.claim(now + joinStartLeadNanos(SpeakerFormat.caps()));
        // Started at once past the group's time it would stay behind its siblings; it joins them in step instead.
        if (start <= now) return firstEmittedSeq != -1 && joinGroup(source);
        playAt(source, start, 0L, AudioDecoder.getReceiver(soundInstance.getReceiverPos()));
        return true;
    }

    // Until its start the source reads the offset it starts from, so the start itself is its first reading.
    private void playAt(int source, long startClock, long skipSamples, ClientAudioReceiver receiver) {
        //? if >=1.20.5 {
        SOFTSourceStartDelay.alSourcePlayAtTimeSOFT(source, startClock);
        //?} else {
        /*AL10.alSourcePlay(source);
        *///?}
        scheduledStart.schedule(startClock);
        if (receiver == null || renderMeasureBroken || !locateMixer(skipSamples)) return;
        receiver.recordDeviceClock(soundInstance, mixerGroupSample, startClock);
    }

    private volatile GroupStartClock heldGroup;

    private boolean holdForGroup(GroupStartClock group, int source) {
        heldGroup = group;
        long now = System.nanoTime();
        int[] start = group.hold(source, now);
        if (start != null) playTogether(start);
        return true;
    }

    public void releaseHeldGroupIfDue() {
        GroupStartClock group = heldGroup;
        if (group == null) return;
        int[] start = group.releaseIfDue(System.nanoTime(), GroupStartClock.HOLD_LIMIT_NANOS);
        if (start != null) playTogether(start);
    }

    private void playTogether(int[] sources) {
        AL10.alSourcePlayv(sources);
    }

    private void restartGroupAfterFailedJoin(ClientAudioReceiver receiver) {
        for (StreamingSoundInstance stream : receiver.streams.values()) {
            stream.setNeedsRestart(true);
        }
    }

    public void onDeviceClockMeasure(long fixedPointSampleOffset, long deviceClockNanos) {
        if (firstEmittedSeq == -1 || !scheduledStart.started(deviceClockNanos)) return;
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        if (receiver == null) return;
        if (renderMeasureBroken) return;
        double sourceOffset = fixedPointSampleOffset / 4_294_967_296.0;
        if (!locateMixer(sourceOffset)) return;
        receiver.recordDeviceClock(soundInstance, mixerGroupSample, deviceClockNanos);
        recordMixer(receiver, deviceClockNanos, ClientAudioReceiver.HEARD_FROM_DEVICE_CLOCK, System.nanoTime());
    }

    private double mixerGroupSample;
    private final ScheduledStart scheduledStart = new ScheduledStart();

    private boolean locateMixer(double queueOffset) {
        if (!handedFrames.locate(queueOffset)) return false;
        mixerGroupSample = handedFrames.locatedGroupSample();
        return true;
    }

    private void recordMixer(ClientAudioReceiver receiver, long deviceClockNanos, long heardAtNanos,
                             long sampledAtNanos) {
        receiver.recordMixer(soundInstance, mixerGroupSample,
                handedFrames.heardDelays(),
                deviceClockNanos, heardAtNanos, handedEndSample(), sampledAtNanos);
    }

    private double handedEndSample() {
        return handedFrames.handedEndSample();
    }

    public void onRenderClock(double sourceOffsetSamples, long latencyNanos, long sampledAtNanos, long device) {
        if (firstEmittedSeq == -1 || renderMeasureBroken) return;
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        if (receiver == null) return;
        if (!locateMixer(sourceOffsetSamples)) return;
        long asClock = Math.round(mixerGroupSample * NANOS_PER_SAMPLE);
        renderClock.offer(asClock, latencyNanos, sampledAtNanos);
        long offset = renderClock.heardOffsetNanos();
        if (offset == DeviceClockMap.UNKNOWN) return;
        recordMixer(receiver, ClientAudioReceiver.NO_DEVICE_CLOCK, asClock - offset, sampledAtNanos);
    }

    private static final double NANOS_PER_SAMPLE = 1_000_000_000.0 / 48_000.0;

    private final DeviceClockMap renderClock =
            new DeviceClockMap();

    private final HandedFrameMap handedFrames = new HandedFrameMap();
    private final HeldFrame held;
    private final StreamFilters filters = new StreamFilters();
    private volatile boolean renderMeasureBroken;

    private long queuedBeyondPlayingBuffer() {
        return renderMeasureBroken ? 0 : handedFrames.samplesBeyondHead();
    }

    public void onBuffersQueued(int alQueued) {
        if (!renderMeasureBroken && alQueued != handedFrames.queuedBuffers()) {
            markMirrorBroken();
            LoggerFactory.getLogger("Soundstage").warn(
                    "OpenAL holds {} buffers for a speaker whose mirror holds {}; "
                            + "edge hold disabled for this stream", alQueued, handedFrames.queuedBuffers());
        }
    }

    public void onBuffersUnqueued(int count) {
        if (!handedFrames.retired(count)) {
            markMirrorBroken();
        }
    }

    private void markMirrorBroken() {
        renderMeasureBroken = true;
        ClientAudioReceiver receiver = AudioDecoder.getReceiver(soundInstance.getReceiverPos());
        if (receiver != null) receiver.forgetDeviceClock(soundInstance);
    }

    @Override
    // The engine deletes the source after this, and may hand its id to another sound.
    public void close() throws IOException {
        boundSource = -1;
        soundInstance.markChannelClosed();
    }
}
