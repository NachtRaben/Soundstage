package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.audio.video.VideoRelay;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.Mastering;
import com.nachtraben.soundstage.core.RetakeJoin;
import com.nachtraben.soundstage.core.ShownPosition;
import com.nachtraben.soundstage.core.StreamSyncState;
import com.nachtraben.soundstage.core.VolumeBoost;
import com.nachtraben.soundstage.core.dsp.SpeakerCrossovers;
import com.nachtraben.soundstage.core.listen.ListenedTrack;
import com.nachtraben.soundstage.core.video.SurroundBuffer;
import com.nachtraben.soundstage.core.video.StallLog;
import com.nachtraben.soundstage.core.video.SurroundFrame;
import com.nachtraben.soundstage.core.video.backend.ServerActivity;
import com.nachtraben.soundstage.network.AudioPacket;
import com.nachtraben.soundstage.core.link.MemberTable;
import com.nachtraben.soundstage.network.NetworkHandler;
import com.nachtraben.soundstage.util.ServerTasks;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.format.AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.format.Pcm16AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import com.sedmelluq.discord.lavaplayer.track.playback.ImmutableAudioFrame;
import dev.armadeus.armalib.audio.opus.OpusCodec;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armalib.platform.Servers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

public class AudioEncoder implements TrackScheduler.JumpListener {
    public static final int SAMPLE_RATE = OpusCodec.SAMPLE_RATE;
    public static final int CHANNELS = OpusCodec.CHANNELS;
    public static final int FRAME_SIZE = OpusCodec.FRAME_SIZE;
    public static final int MAX_PACKET_SIZE = OpusCodec.MAX_PACKET_SIZE;

    // Burst the shortest lead, never the longest: whatever arrives before a client starts becomes its latency.
    // Woken early by a track starting; the wait only bounds how long a missed wake can hold a start.
    private static final long IDLE_WAIT_NANOS = 1_000_000_000L;
    private static final long PREFILL_NANOS =
            StreamSyncState.PREROLL_FRAMES * AudibleClock.FRAME_NANOS;

    private final OpusCodec.Encoder encoder = new OpusCodec.Encoder();
    private volatile boolean isRunning = false;
    private static final long RESTART_AFTER_NANOS = 10_000_000_000L;
    private volatile Thread encoderThread = null;
    private long sequence = 0;
    private long sendFailures = 0;

    private SurroundBuffer surround;
    private final Mastering mastering = new Mastering();
    private final SpeakerSettingsTold settingsTold = new SpeakerSettingsTold();
    private final ListenerAnnouncer announcer = new ListenerAnnouncer();
    private final SurroundFrame surroundFrame =
            new SurroundFrame();
    private OpusCodec.Encoder frontEncoder;
    private OpusCodec.Encoder centreEncoder;
    private OpusCodec.Encoder surroundEncoder;

    public void setSurround(SurroundBuffer surround) {
        this.surround = surround;
    }

    static final long SEEK_JUMP_MILLIS = 250;
    static final long PICTURE_HOLD_NANOS = 3_000_000_000L;

    private VideoRelay relay;
    private long skipSoundUntil = Long.MIN_VALUE;
    private boolean skippedFlush;
    private boolean resumedStart;
    static final long RESUME_MIN_MILLIS = 1_000;
    static final long KEYFRAME_SKIP_LIMIT_MILLIS = 3_500;
    private long lastTimecode = Long.MIN_VALUE;
    private AudioTrack lastTrack;

    public void setVideoRelay(@Nullable VideoRelay relay) {
        this.relay = relay;
    }

    static final long SEEK_ARRIVED_MILLIS = 1_000;
    private volatile long seekTarget = Long.MIN_VALUE;
    private boolean seekFlushSent;

    private volatile ShownPosition shownPosition = new ShownPosition();

    public void setShownPosition(ShownPosition shown) {
        shownPosition = shown;
    }

    private volatile long seekFrom = Long.MIN_VALUE;
    private boolean trackChanged;
    private boolean trackStarted;

    private final AtomicBoolean retakeJump = new AtomicBoolean();
    private final AtomicReference<RetakeJoin> retakeJoin = new AtomicReference<>();

    @Override
    public void seekRequested(long position, boolean retake) {
        retakeJump.set(retake);
        retakeJoin.set(retake ? new RetakeJoin(SEEK_JUMP_MILLIS) : null);
        seekFlushSent = false;
        seekFrom = lastTimecode;
        seekTarget = position;
    }

    private static final AudioDataFormat FRAME_FORMAT = new Pcm16AudioDataFormat(CHANNELS, SAMPLE_RATE, FRAME_SIZE,
            true);

    // With nothing buffered from the old position, one silent
    // frame still tells the clients to drop their queue at once.
    private AudioFrame seekFlushFrame() {
        if (seekTarget == Long.MIN_VALUE || seekFlushSent || lastTimecode == Long.MIN_VALUE
                || retakeJoin.get() != null) {
            return null;
        }
        return new ImmutableAudioFrame(lastTimecode + 20, new byte[FRAME_SIZE * CHANNELS * 2], 100, FRAME_FORMAT);
    }

    // Frames the decoder read before it noticed the seek can
    // still come out; they stay silent until the target's arrive.
    boolean oldPosition(long timecode, boolean jumped, boolean startedTrack) {
        long target = seekTarget;
        if (target == Long.MIN_VALUE) return false;
        if (arrived(timecode, jumped, startedTrack, target, seekFrom)) {
            seekTarget = Long.MIN_VALUE;
            return false;
        }
        return true;
    }

    // Any track starting ends the silence, the same one again included. A jump within the track ends it only when it
    // lands nearer the target than the old position had got: the decoder hands over frames it read ahead of the seek.
    static boolean arrived(long timecode, boolean jumped, boolean startedTrack, long target, long from) {
        if (startedTrack || Math.abs(timecode - target) <= SEEK_ARRIVED_MILLIS) return true;
        if (!jumped) return false;
        return from == Long.MIN_VALUE || Math.abs(timecode - target) < Math.abs(timecode - from);
    }

    private boolean jumped(AudioPlayer player, AudioFrame frame) {
        AudioTrack track = player.getPlayingTrack();
        long timecode = frame.getTimecode();
        boolean sameTrack = track != null && track == lastTrack;
        boolean otherTrack = track != null && lastTrack != null && track != lastTrack
                && !Objects.equals(track.getIdentifier(), lastTrack.getIdentifier());
        boolean jump = track != null && lastTrack != null && lastTimecode != Long.MIN_VALUE
                && (otherTrack || Math.abs(timecode - (lastTimecode + 20)) > SEEK_JUMP_MILLIS);
        resumedStart = !sameTrack && track != null && timecode >= RESUME_MIN_MILLIS;
        trackChanged = otherTrack;
        trackStarted = !sameTrack && track != null && lastTrack != null;
        lastTrack = track;
        lastTimecode = timecode;
        return jump;
    }

    static final long SKIP_TO_KEYFRAME_MIN_MILLIS = 60;

    // A jump's first frame waits one turn while a silent flush sends the clients' old sound away, so they never play it
    // through the wait for the picture.
    private AudioFrame afterFlush;

    private boolean waitsForPicture(long timecode) {
        VideoRelay waitingFor = relay;
        return waitingFor != null && waitingFor.pictureExpected() && !waitingFor.keyframeKnown();
    }

    @Override
    public void playable() {
        Thread thread = encoderThread;
        if (thread != null) LockSupport.unpark(thread);
    }

    private final AtomicBoolean cutPending = new AtomicBoolean();

    @Override
    public void cutRequested() {
        cutPending.set(true);
        playable();
    }

    // With nothing new ready, one silent frame sent as a flush makes every listener drop the sound it holds; a frame
    // that is ready flushes it anyway when it belongs to another track.
    private void sendCut(ServerLevel level, BlockPos pos, ReceiverAudience<ServerPlayer> audience,
                         @Nullable IAudioReceiver receiver) {
        if (lastTimecode == Long.MIN_VALUE) return;
        byte[] opusBytes = encoder.encodeBigEndian(new byte[FRAME_SIZE * CHANNELS * 2]);
        if (opusBytes == null) return;
        int volume = receiver != null ? receiver.getVolume() : IAudioReceiver.DEFAULT_VOLUME;
        int crossoverHz = receiver != null ? receiver.getCrossoverHz() : SpeakerCrossovers.DEFAULT_HZ;
        try {
            MemberTable.Snapshot members = audience.source().snapshot();
            NetworkHandler.sendToTracking(level, pos, audience, members, volume,
                    new AudioPacket(pos, members.revision(), sequence, opusBytes, false, lastTimecode + 20, null,
                            AudioPacket.Stream.SERVER, null, crossoverHz, true), settingsTold);
            sequence++;
        } catch (Exception ex) {
            LoggerFactory.getLogger("Soundstage").debug("Receiver {} could not tell its listeners to drop their sound",
                    pos, ex);
        }
    }

    @Override
    public void restartRequested(boolean retake) {
        retakeJump.set(retake);
    }

    // A retake's frames join the sound the clients hold: never a flush, and never a resume that starts them again.
    RetakeJoin.Take joinRetake(AudioPlayer player, AudioFrame frame) {
        RetakeJoin join = retakeJoin.get();
        if (join == null) return null;
        if (player.getPlayingTrack() != lastTrack || lastTimecode == Long.MIN_VALUE) {
            retakeJoin.compareAndSet(join, null);
            return null;
        }
        RetakeJoin.Take take = join.take(lastTimecode, frame.getTimecode());
        if (take == RetakeJoin.Take.JOINED || take == RetakeJoin.Take.JUMP) {
            if (retakeJoin.compareAndSet(join, null) && take == RetakeJoin.Take.JOINED) retakeJump.set(false);
        }
        return take;
    }

    // The server's own retake never makes the sound wait: the picture joins the sound's clock at its next keyframe.
    // A retake keeps its track, so another track's start still waits.
    boolean jumpWaitsForPicture(boolean otherTrack) {
        return !retakeJump.getAndSet(false) || otherTrack;
    }

    private long holdForPicture(long timecode) {
        VideoRelay waitingFor = relay;
        if (waitingFor == null) return Long.MIN_VALUE;
        long until = System.nanoTime() + PICTURE_HOLD_NANOS;
        // Only until the run's first keyframe: one past the window,
        // as a picture passed on from mid-GOP, comes no nearer.
        while (isRunning && waitingFor.pictureExpected() && !waitingFor.keyframeKnown()
                && System.nanoTime() < until) {
            LockSupport.parkNanos(10_000_000L);
        }
        if (!waitingFor.pictureExpected() || !waitingFor.keyframeNear(timecode)) return Long.MIN_VALUE;
        long keyframe = waitingFor.keyframeMillis();
        return keyframe - timecode >= SKIP_TO_KEYFRAME_MIN_MILLIS ? keyframe : Long.MIN_VALUE;
    }

    public void startEncodingLoop(AudioPlayer player, ServerLevel level, BlockPos pos,
                                   ReceiverAudience<ServerPlayer> audience,
                                   @Nullable IAudioReceiver receiver) {
        isRunning = true;
        encoderThread = DaemonThreads.create("Soundstage-Encoder-" + pos.toShortString(), () -> {
            long startedNanos = System.nanoTime();
            long nextFrameNanos = startedNanos - PREFILL_NANOS;
            long lastSentNanos = 0L;
            long dryNanos = 0L;
            boolean dryForSeek = false;
            long pausedSince = 0L;
            boolean pausedForServer = false;
            String receiverName = "receiver " + pos.toShortString();
            while (isRunning) {
                try {
                    applyServerPauseState(player, level, pos);
                    retake(player, level, pos);
                    String listened = !player.isPaused() && player.getPlayingTrack() instanceof ListenedTrack track
                            ? track.key() : null;
                    // Each listener's game masters a station it fetches, so the server's stream lifts nothing.
                    if (listened != null) {
                        mastering.reset();
                        audience.lift(mastering.playedSteps());
                    }
                    announcer.step(level, pos, audience, receiver, listened, settingsTold, System.nanoTime());
                    if (listened != null) {
                        // Each listener fetches this item: its silence is taken and dropped, and nothing is owed after.
                        // Taking it is this item's sound going out, so the receiver stops waiting for its first.
                        int seeksAtPull = shownPosition.seeks();
                        AudioFrame silence;
                        for (int taken = 0; taken < 5 && (silence = player.provide()) != null; taken++) {
                            shownPosition.played(seeksAtPull, silence.getTimecode());
                        }
                        noteHeard(announcer.told(), System.nanoTime());
                        dryNanos = 0L;
                        pausedSince = 0L;
                        nextFrameNanos = System.nanoTime() - PREFILL_NANOS;
                        LockSupport.parkNanos(ListenerAnnouncer.STEP_NANOS);
                        continue;
                    }
                    if (player.isPaused()) {
                        settingsTold.heard(audience.hearers());
                        if (pausedSince == 0L) {
                            pausedSince = System.nanoTime();
                            pausedForServer = autoPausedForServer;
                        }
                        LockSupport.parkNanos(AudibleClock.FRAME_NANOS);
                        dryNanos = 0L;
                        continue;
                    }
                    if (pausedSince != 0L) {
                        long held = System.nanoTime() - pausedSince;
                        // A paused game stops its listener's sound too: carry on as if no time had passed.
                        if (pausedForServer) {
                            nextFrameNanos += held;
                            if (lastSentNanos != 0L) lastSentNanos += held;
                        } else {
                            nextFrameNanos = System.nanoTime() - PREFILL_NANOS;
                        }
                        pausedSince = 0L;
                    }
                    int seeksAtPull = shownPosition.seeks();
                    boolean flushed = afterFlush != null;
                    AudioFrame frame = flushed ? afterFlush : player.provide(20, TimeUnit.MILLISECONDS);
                    afterFlush = null;
                    if (frame == null) frame = seekFlushFrame();
                    if (cutPending.getAndSet(false) && frame == null) sendCut(level, pos, audience, receiver);
                    if (frame != null) {
                        if (dryNanos != 0L && player.getPlayingTrack() != null
                                && player.getPlayingTrack() == lastTrack) {
                            StallLog.waited(dryForSeek ? "server sound after a seek" : "server sound", receiverName,
                                    frame.getTimecode() + " ms",
                                    (System.nanoTime() - dryNanos) / 1_000_000L);
                        }
                        dryNanos = 0L;
                        RetakeJoin.Take join = flushed ? null : joinRetake(player, frame);
                        if (join == RetakeJoin.Take.DROP) continue;
                        boolean joining = join == RetakeJoin.Take.SEND || join == RetakeJoin.Take.JOINED;
                        long before = lastTimecode;
                        boolean flush = jumped(player, frame) || flushed;
                        boolean muted = oldPosition(frame.getTimecode(), flush, trackStarted);
                        if (muted) {
                            flush = !seekFlushSent;
                            seekFlushSent = true;
                        } else if (flush && !flushed && before != Long.MIN_VALUE && (trackChanged || !retakeJump.get())
                                && waitsForPicture(frame.getTimecode())) {
                            afterFlush = frame;
                            frame = new ImmutableAudioFrame(before + 20, new byte[FRAME_SIZE * CHANNELS * 2], 100,
                                    FRAME_FORMAT);
                            lastTimecode = before + 20;
                            muted = true;
                        } else if (flush || resumedStart) {
                            skipSoundUntil = Long.MIN_VALUE;
                            if (jumpWaitsForPicture(trackChanged)) {
                                long holdFrom = System.nanoTime();
                                skipSoundUntil = holdForPicture(frame.getTimecode());
                                StallLog.waited("server sound held for the picture", receiverName,
                                        frame.getTimecode() + " ms", (System.nanoTime() - holdFrom) / 1_000_000L);
                            }
                            nextFrameNanos = System.nanoTime() - PREFILL_NANOS;
                            if (skipSoundUntil != Long.MIN_VALUE) {
                                LoggerFactory.getLogger("Soundstage").debug("Receiver {} skips its "
                                        + "sound from {} ms to the picture's keyframe at {} ms",
                                        pos.toShortString(), frame.getTimecode(), skipSoundUntil);
                            }
                        }
                        if (skipSoundUntil != Long.MIN_VALUE) {
                            if (frame.getTimecode() + 20 <= skipSoundUntil
                                    && frame.getTimecode() >= skipSoundUntil - KEYFRAME_SKIP_LIMIT_MILLIS) {
                                skippedFlush = true;
                                continue;
                            }
                            skipSoundUntil = Long.MIN_VALUE;
                            if (skippedFlush) {
                                flush = true;
                                skippedFlush = false;
                                nextFrameNanos = System.nanoTime() - PREFILL_NANOS;
                            }
                        }
                        byte[] pcm = frame.getData();
                        if (muted) Arrays.fill(pcm, (byte) 0);
                        int volume = receiver != null ? receiver.getVolume()
                                : IAudioReceiver.DEFAULT_VOLUME;
                        boolean levelling = receiver != null && receiver.isLevelling();
                        int crossoverHz = receiver != null ? receiver.getCrossoverHz() : SpeakerCrossovers.DEFAULT_HZ;
                        AudioPacket.Stream stream = AudioPacket.Stream.SERVER;
                        AudioPacket.ClientMastering clientMastering = null;
                        byte[] opusBytes;
                        AudioPacket.SurroundBlock surroundBlock = null;
                        if (player.getPlayingTrack() instanceof LiveInputTrack live && silent(pcm)) {
                            clientMastering = new AudioPacket.ClientMastering(volume, levelling);
                            mastering.reset();
                            byte[] forwarded = live.takeForwarded(frame.getTimecode());
                            if (forwarded != null) {
                                stream = AudioPacket.Stream.SHARE;
                                opusBytes = forwarded;
                            } else {
                                opusBytes = encoder.encodeBigEndian(pcm);
                            }
                        } else {
                            boolean surroundRead = readSurround(frame);
                            if (surroundRead) surroundFrame.applyVolume(muted ? 0 : volume);
                            double[] gains = gains(pcm, surroundRead, volume, levelling);
                            if (gains != null) VolumeBoost.apply(pcm, gains);
                            opusBytes = encoder.encodeBigEndian(pcm);
                            surroundBlock = surroundRead ? surroundBlock(gains) : null;
                        }
                        audience.lift(mastering.playedSteps());
                        if (opusBytes != null) {
                            long sentNanos = System.nanoTime();
                            boolean resumed = !joining && lastSentNanos != 0L
                                    && sentNanos - lastSentNanos > AudioPacket.RESUME_GAP_NANOS;
                            lastSentNanos = sentNanos;
                            try {
                                MemberTable.Snapshot members = audience.source().snapshot();
                                Set<ServerPlayer> heard = NetworkHandler.sendToTracking(level, pos, audience, members,
                                        volume, new AudioPacket(pos, members.revision(), sequence, opusBytes, resumed,
                                                frame.getTimecode(), surroundBlock, stream, clientMastering,
                                                crossoverHz, flush), settingsTold);
                                noteSent(heard, sentNanos, opusBytes.length + surroundBytes(surroundBlock));
                            } catch (Exception ex) {
                                if (sendFailures++ == 0) {
                                    LoggerFactory.getLogger("Soundstage").error(
                                            "Audio delivery for receiver {} failed; later failures are counted, "
                                                    + "not logged",
                                            pos, ex);
                                }
                            }

                            if (!muted) shownPosition.played(seeksAtPull, frame.getTimecode());
                            sequence++;
                        }

                        nextFrameNanos += AudibleClock.FRAME_NANOS;
                        long sleepNanos = nextFrameNanos - System.nanoTime();
                        if (sleepNanos > 0) {
                            LockSupport.parkNanos(sleepNanos);
                        }
                    } else {
                        if (dryNanos == 0L) {
                            dryNanos = System.nanoTime();
                            dryForSeek = seekTarget != Long.MIN_VALUE;
                        }
                        // While a retake joins, the clients play from their queue: what they played is sent at once.
                        if (retakeJoin.get() != null) {
                            nextFrameNanos = Math.max(nextFrameNanos, System.nanoTime() - PREFILL_NANOS);
                            LockSupport.parkNanos(AudibleClock.FRAME_NANOS);
                            continue;
                        }
                        // Nothing to play: wait for a track instead of waking fifty times a second, and fill the
                        // clients at once when one starts.
                        if (player.getPlayingTrack() == null) {
                            settingsTold.heard(audience.hearers());
                            LockSupport.parkNanos(IDLE_WAIT_NANOS);
                            nextFrameNanos = System.nanoTime() - PREFILL_NANOS;
                            continue;
                        }
                        nextFrameNanos += AudibleClock.FRAME_NANOS;
                        long sleepNanos = nextFrameNanos - System.nanoTime();
                        if (sleepNanos > 0) {
                            LockSupport.parkNanos(sleepNanos);
                        } else {
                            nextFrameNanos = System.nanoTime();
                        }
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    LoggerFactory.getLogger("Soundstage").error(
                            "Encoder loop for receiver {} stopped on an error; it is started again", pos, e);
                    failedAfterNanos = Math.max(1L, System.nanoTime() - startedNanos);
                    break;
                }
            }
            try {
                announcer.step(level, pos, audience, receiver, null, settingsTold, System.nanoTime());
            } catch (RuntimeException e) {
                LoggerFactory.getLogger("Soundstage").debug("Receiver {} could not tell its listeners it stopped",
                        pos, e);
            }
            encoder.close();
            if (frontEncoder != null) {
                frontEncoder.close();
                centreEncoder.close();
                surroundEncoder.close();
            }
        });
        encoderThread.start();
    }

    private volatile boolean autoPausedForServer = false;

    boolean pausedForServer() {
        return autoPausedForServer;
    }

    private static final long HEARD_NANOS = 1_000_000_000L;
    private volatile long heardNanos;
    private volatile List<UUID> listeners = List.of();

    private void noteSent(Set<ServerPlayer> heard, long nowNanos, int bytes) {
        if (heard.isEmpty()) return;
        ServerActivity.SERVER.soundSent((long) bytes * heard.size());
        noteHeard(heard, nowNanos);
    }

    // The panel reads who hears once a second, so the list is copied no more often than that.
    private void noteHeard(Set<ServerPlayer> heard, long nowNanos) {
        if (heard.isEmpty() || nowNanos - heardNanos < HEARD_NANOS / 2) return;
        List<UUID> ids = new ArrayList<>(heard.size());
        for (ServerPlayer player : heard) ids.add(player.getUUID());
        listeners = List.copyOf(ids);
        heardNanos = nowNanos;
    }

    private static int surroundBytes(@Nullable AudioPacket.SurroundBlock block) {
        return block == null ? 0 : block.flFr().length + block.clfe().length + block.slSr().length;
    }

    public List<UUID> listeners(long nowNanos) {
        return isRunning && nowNanos - heardNanos <= 2 * HEARD_NANOS ? listeners : List.of();
    }

    private final RetakeQuestions retakes = new RetakeQuestions();

    private void retake(AudioPlayer player, ServerLevel level, BlockPos pos) {
        retakes.look(player.getPlayingTrack(), level.getServer(), (track, surround, picture) -> {
            TrackScheduler scheduler = AudioManagerState.scheduler(pos, level);
            if (scheduler != null && player.getPlayingTrack() == track) scheduler.retake(surround, picture);
        });
    }

    private void applyServerPauseState(AudioPlayer player, ServerLevel level, BlockPos pos) {
        MinecraftServer server = level.getServer();
        if (server == null) return;

        boolean serverPaused = Servers.isPaused(server);

        if (serverPaused && !autoPausedForServer) {
            if (!player.isPaused()) {
                player.setPaused(true);
                autoPausedForServer = true;
            }
        } else if (!serverPaused && autoPausedForServer) {
            autoPausedForServer = false;
            ServerTasks.post(server, () -> AudioManager.get().resumeAfterServerPause(pos, level, player));
        }
    }

    private double[] gains(byte[] pcm, boolean surroundRead, int volume, boolean levelling) {
        return mastering.gains(pcm, surroundRead ? surroundFrame.samples() : null, volume, levelling);
    }

    private static boolean silent(byte[] pcm) {
        for (byte b : pcm) {
            if (b != 0) return false;
        }
        return true;
    }

    private boolean readSurround(AudioFrame frame) {
        if (surround == null || !surround.wanted()) return false;
        return surround.read(frame.getTimecode() * (OpusCodec.SAMPLE_RATE / 1000), AudibleClock.FRAME_SAMPLES,
                surroundFrame.samples());
    }

    private AudioPacket.SurroundBlock surroundBlock(double[] gains) {
        surroundFrame.split(gains);
        if (frontEncoder == null) {
            frontEncoder = new OpusCodec.Encoder();
            centreEncoder = new OpusCodec.Encoder();
            surroundEncoder = new OpusCodec.Encoder();
        }
        byte[] front = frontEncoder.encode(surroundFrame.front());
        byte[] centre = centreEncoder.encode(surroundFrame.centreAndLfe());
        byte[] rear = surroundEncoder.encode(surroundFrame.surround());
        return front == null || centre == null || rear == null ? null
                : new AudioPacket.SurroundBlock(front, centre, rear);
    }

    public void stop() {
        isRunning = false;
        if (encoderThread != null) {
            encoderThread.interrupt();
        }
    }

    // How long the loop ran before an error ended it; 0 while it runs, or after a stop.
    private volatile long failedAfterNanos;

    // Started again unasked only when it ran a while first: a fault at every start would loop.
    boolean failedAfterRunning() {
        return failedAfterNanos >= RESTART_AFTER_NANOS;
    }

    public boolean isAlive() {
        return encoderThread != null && encoderThread.isAlive();
    }
}
