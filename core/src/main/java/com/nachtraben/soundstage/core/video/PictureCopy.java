package com.nachtraben.soundstage.core.video;

import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.host.VideoFrame;
import dev.armadeus.armaweave.media.DecodedFrame;
import dev.armadeus.armaweave.media.EncodedChunk;
import dev.armadeus.armaweave.media.Failure;
import dev.armadeus.armaweave.media.Hardware;
import dev.armadeus.armaweave.media.MediaException;
import dev.armadeus.armaweave.media.VideoDecoder;
import dev.armadeus.armaweave.media.VideoDecoderConfig;
import dev.armadeus.armaweave.media.VideoEncoder;
import dev.armadeus.armaweave.media.VideoEncoderConfig;
import dev.armadeus.armaweave.media.VideoEncoderOutput;
import dev.armadeus.armaweave.media.process.DecoderProcess;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

// A run's pictures made into a copy on the way to the relay, decoded and encoded on the copy's own thread, so the
// run's thread, which also makes the sound, never waits on a picture. The sound timings pass as they are.
public final class PictureCopy implements RunListener, AutoCloseable {

    // How long a picture may wait for the copy before what waits is let go and it starts again at the next keyframe:
    // real time, so a seek's run-up from an earlier keyframe, fed at once, is not taken for the copy falling behind.
    static final long MAX_WAITING_NANOS = 8_000_000_000L;
    // A run reads about five seconds at once; this holds that of a film at 4K Blu-ray's top rate, as the relay's bound.
    static final long MAX_WAITING_BYTES = 96L << 20;
    // The run's end waits this long for the last pictures; its sound has all been made by then.
    static final long FINISH_WAIT_NANOS = 5_000_000_000L;
    static final long CLOSE_WAIT_MILLIS = 2_000;

    // Only the encoder's open throws Refused; either open throws Unanswered where the process could not answer.
    public interface Opener {
        // fit is the encoder's input: a decoder that scales on the card gives pictures at its size.
        VideoDecoder decoder(VideoDecoderConfig config, VideoEncoderConfig fit) throws MediaException;

        VideoEncoder encoder(VideoEncoderConfig config) throws MediaException;

        // The decoder process as it stands, or null where there is none. Asked on the copy's own thread, since asking
        // may wait out the process's start.
        default DecoderProcess.Status processStatus() {
            return null;
        }

        // False once the decoder process is gone for good, so a copy lost with it is not planned again.
        default boolean processRuns() {
            return true;
        }
    }

    // An opener's answer that no encoder of the copy's path takes it: the next plan leaves that path out.
    public static final class Refused extends MediaException {
        public Refused(String message) {
            super(message);
        }
    }

    // An open the decoder process did not answer itself: it crashed or restarted during it, or its encoders are not
    // known yet. The next plan may try the same path again.
    public static final class Unanswered extends MediaException {
        public Unanswered(String message, Throwable cause) {
            super(message, cause);
        }
    }

    // Why a copy failed, for its next plan: its encoder refused the format, the decoder process was lost under it and
    // runs again, or the copy failed on its own, which gives the picture up.
    public enum Lost {
        FAILED,
        REFUSED,
        PROCESS
    }

    // A codec that stopped during the copy, with whose failure it was.
    private static final class Stopped extends MediaException {
        private final Lost lost;

        Stopped(String message, Lost lost) {
            super(message);
            this.lost = lost;
        }
    }

    // An open the decoder process answered itself: the same process ran before and after it, with no crash between.
    public static boolean answeredByProcess(DecoderProcess.Status before, DecoderProcess.Status after) {
        return before != null && after != null && before.pid() > 0 && before.pid() == after.pid()
                && before.crashes() == after.crashes();
    }

    // Whether the decoder process can run again: not once it stopped for good on its crashes, nor while its last start
    // failed, which each open would only try again; null is before its first start.
    public static boolean runsAgain(DecoderProcess.Status status) {
        if (status == null) return true;
        DecoderProcess.State state = status.state();
        return state != DecoderProcess.State.UNAVAILABLE
                && !(state == DecoderProcess.State.NOT_STARTED && status.starts() > 0);
    }

    // Whose failure stopped a codec: a crash, hang or broken link that lost the process says nothing of the format, the
    // encoder's own error before its first picture refuses it, and any other, or a run the process closed alone, fails.
    static Lost stoppedBy(Failure failure, boolean encoderBeforePicture, BooleanSupplier processLost) {
        if (failure == null) return Lost.FAILED;
        if (failure.kind() != Failure.Kind.DECODE) return processLost.getAsBoolean() ? Lost.PROCESS : Lost.FAILED;
        return encoderBeforePicture ? Lost.REFUSED : Lost.FAILED;
    }

    // The source's picture as the decoder is told of it; width and height 0 where not known.
    public record Input(VideoStream stream, int width, int height) {
    }

    // card is whether the graphics card encodes it, else the processor's encoders do.
    public record Target(VideoStream stream, int width, int height, int kbps, boolean card) {
        public Target(VideoStream stream, int width, int height, int kbps) {
            this(stream, width, height, kbps, true);
        }
    }

    private final RunListener out;
    private final Input input;
    private final Target target;
    private final Opener opener;
    private final Consumer<String> failed;
    private final CopySchedule schedule = new CopySchedule();
    private final Object lock = new Object();
    private final ArrayDeque<Waiting> waiting = new ArrayDeque<>();
    private final LongSupplier clock;
    private final Queue<VideoAccessUnit> made = new ConcurrentLinkedQueue<>();
    private long waitingBytes;
    private boolean seekingKeyframe = true;
    private boolean ending;
    private boolean finished;
    private volatile boolean closed;
    private final Object outLock = new Object();
    private Thread worker;
    private VideoDecoder decoder;
    private DecoderProcess.Status opened;
    private volatile VideoEncoder encoder;
    private volatile String failure;
    private volatile Lost lost = Lost.FAILED;
    private volatile long workNanos;
    private volatile long pictures;
    private volatile long encodeNanosAverage = -1;
    private volatile long fedPts90k = Long.MIN_VALUE;
    private volatile long madePts90k = Long.MIN_VALUE;

    public PictureCopy(RunListener out, Input input, Target target, Opener opener, Consumer<String> failed) {
        this(out, input, target, opener, failed, System::nanoTime);
    }

    PictureCopy(RunListener out, Input input, Target target, Opener opener, Consumer<String> failed,
                LongSupplier clock) {
        this.clock = clock;
        this.out = out;
        this.input = input;
        this.target = target;
        this.opener = opener;
        this.failed = failed;
    }

    @Override
    public void onVideo(VideoAccessUnit unit) {
        forwardMade();
        if (failure != null) return;
        if (unit.pts90k() > fedPts90k) fedPts90k = unit.pts90k();
        if (seekingKeyframe && !unit.keyframe()) return;
        synchronized (lock) {
            if (closed || ending) return;
            long now = clock.getAsLong();
            if (overfull(unit, now)) {
                waiting.clear();
                waitingBytes = 0;
                if (!unit.keyframe()) {
                    seekingKeyframe = true;
                    return;
                }
            }
            seekingKeyframe = false;
            waiting.add(new Waiting(unit, now));
            waitingBytes += unit.annexB().length;
            if (worker == null) {
                worker = DaemonThreads.create("Soundstage-Picture-Copy", this::work);
                worker.start();
            }
            lock.notifyAll();
        }
    }

    private boolean overfull(VideoAccessUnit unit, long now) {
        Waiting oldest = waiting.peekFirst();
        return oldest != null && (waitingBytes + unit.annexB().length > MAX_WAITING_BYTES
                || now - oldest.since() > MAX_WAITING_NANOS);
    }

    @Override
    public void onAudio(long pts90k, int frames) {
        forwardMade();
        synchronized (outLock) {
            out.onAudio(pts90k, frames);
        }
    }

    @Override
    public void onSoundDelay(long millis) {
        forwardMade();
        synchronized (outLock) {
            out.onSoundDelay(millis);
        }
    }

    // At the run's own end: what the decoder and encoder still hold goes out.
    public void finish() {
        synchronized (lock) {
            ending = true;
            if (worker == null || closed) return;
            lock.notifyAll();
            long end = System.nanoTime() + FINISH_WAIT_NANOS;
            try {
                for (long left = FINISH_WAIT_NANOS; !finished && left > 0; left = end - System.nanoTime()) {
                    TimeUnit.NANOSECONDS.timedWait(lock, left);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        forwardMade();
    }

    // The copy's thread hands a picture on as soon as it is made: the run's thread may be waiting on sound that is held
    // until that picture arrives. One lock keeps what follows hearing one call at a time, pictures in order.
    private void forwardMade() {
        synchronized (outLock) {
            VideoAccessUnit unit;
            while (!closed && (unit = made.poll()) != null) out.onVideo(unit);
        }
    }

    private void work() {
        try {
            while (true) {
                VideoAccessUnit unit;
                synchronized (lock) {
                    while (!closed && waiting.isEmpty() && (!ending || finished)) lock.wait();
                    if (closed) return;
                    Waiting next = waiting.poll();
                    unit = next == null ? null : next.unit();
                    if (unit != null) waitingBytes -= unit.annexB().length;
                }
                if (unit != null) {
                    copy(unit);
                    forwardMade();
                    continue;
                }
                flushCodecs();
                forwardMade();
                synchronized (lock) {
                    finished = true;
                    lock.notifyAll();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (decoder != null) decoder.close();
            VideoEncoder open = encoder;
            if (open != null) open.close();
            synchronized (lock) {
                finished = true;
                lock.notifyAll();
            }
        }
    }

    private void copy(VideoAccessUnit unit) {
        if (failure != null) return;
        try {
            if (decoder == null) {
                VideoStream stream = input.stream() != null && input.stream().codec() == unit.codec()
                        ? input.stream() : VideoStream.of(unit.codec());
                decoder = opener.decoder(StreamConfigs.config(stream, unit.annexB(), input.width(), input.height()),
                        encoderConfig(target));
                opened = opener.processStatus();
            }
            decoder.decode(EncodedChunk.builder().data(unit.annexB()).ptsNanos(nanos(unit.pts90k()))
                    .key(unit.keyframe()).build());
            drainDecoder();
            if (!decoder.alive()) throw stopped("decoder", decoder.failure(), false);
        } catch (MediaException | RuntimeException e) {
            fail(reason(e), lost(e));
        }
    }

    private void flushCodecs() {
        if (failure != null || decoder == null) return;
        try {
            decoder.flush();
            drainDecoder();
            if (encoder != null) {
                encoder.flush();
                drainEncoder();
            }
        } catch (MediaException | RuntimeException e) {
            fail(reason(e), lost(e));
        }
    }

    private void drainDecoder() throws MediaException {
        DecodedFrame frame;
        // Closing waits for this thread, so it stops at the next picture instead of encoding all the decoder holds.
        while (!closed && (frame = decoder.poll()) != null) {
            try (DecodedFrame held = frame) {
                // A card's decode and encode times span its whole pipeline: they are not the processors' work.
                if (held.decoderWorkNanos() > 0 && !decoder.onCard()) workNanos += held.decoderWorkNanos();
                CopySchedule.Take take = schedule.take(held.frame().ptsNanos());
                if (take == CopySchedule.Take.SKIP) continue;
                encode(held.frame(), take == CopySchedule.Take.KEYFRAME);
            }
        }
    }

    private void encode(VideoFrame frame, boolean keyframe) throws MediaException {
        if (encoder == null) encoder = opener.encoder(encoderConfig(target));
        encoder.encode(frame, keyframe);
        drainEncoder();
        if (!encoder.alive()) throw stopped("encoder", encoder.failure(), pictures == 0);
    }

    private Stopped stopped(String codec, Failure failure, boolean encoderBeforePicture) {
        String told = failure == null || failure.message() == null ? "no reason given" : failure.message();
        return new Stopped("the " + codec + " stopped: " + told, stoppedBy(failure, encoderBeforePicture,
                () -> !answeredByProcess(opened, opener.processStatus()) && opener.processRuns()));
    }

    // A copy lost with its decoder process is planned again only while the process can run again.
    private Lost lost(Exception e) {
        if (e instanceof Stopped stopped) return stopped.lost;
        if (e instanceof Refused) return Lost.REFUSED;
        return e instanceof Unanswered && opener.processRuns() ? Lost.PROCESS : Lost.FAILED;
    }

    private void drainEncoder() {
        VideoEncoderOutput output;
        while ((output = encoder.poll()) != null) {
            EncodedChunk chunk = output.chunk();
            if (chunk.encodeNanos() > 0 && !target.card()) workNanos += chunk.encodeNanos();
            pictures++;
            encodeNanosAverage = encoder.encodeNanosAverage();
            long pts = ninety(chunk.ptsNanos());
            if (pts > madePts90k) madePts90k = pts;
            made.add(new VideoAccessUnit(pts, pts, chunk.key(), chunk.data(), target.stream().codec()));
        }
    }

    private void fail(String why, Lost lost) {
        if (failure != null) return;
        this.lost = lost;
        failure = why;
        failed.accept(why);
    }

    public static VideoEncoderConfig encoderConfig(Target target) {
        VideoStream stream = target.stream();
        return VideoEncoderConfig.builder().codec(StreamConfigs.codec(stream.codec()))
                .codecString(StreamConfigs.encoderCodecString(stream, target.width(), target.height()))
                .width(target.width()).height(target.height()).bitrate(target.kbps() * 1000L)
                .framerate(1e9 / CopySchedule.SPACING_NANOS)
                .hardware(target.card() ? Hardware.PREFER_HARDWARE : Hardware.PREFER_SOFTWARE)
                .hdrToSdr(stream.hdr() ? VideoEncoderConfig.HdrToSdr.NEVER : VideoEncoderConfig.HdrToSdr.ALWAYS)
                .latencyMode(VideoEncoderConfig.LatencyMode.REALTIME)
                .bitrateMode(VideoEncoderConfig.BitrateMode.CONSTANT)
                .bitstreamFormat(VideoEncoderConfig.BitstreamFormat.ANNEX_B).build();
    }

    // Rounded, so a unit's time comes back to the tick it went in at after the trip through nanoseconds.
    private static long ninety(long nanos) {
        return Math.floorDiv(nanos * 9 + 50_000, 100_000);
    }

    private static long nanos(long pts90k) {
        return Math.multiplyExact(pts90k, 100_000L) / 9;
    }

    public Target target() {
        return target;
    }

    public String failure() {
        return failure;
    }

    // Why the copy failed, once it has.
    public Lost lost() {
        return failure == null ? null : lost;
    }

    // What the decoder and encoder spent on this copy, in nanoseconds, as their processes report it.
    public long workNanos() {
        return workNanos;
    }

    public long pictures() {
        return pictures;
    }

    public boolean fed() {
        return fedPts90k != Long.MIN_VALUE;
    }

    // How far, in film time, the newest picture made is behind the newest one given; nothing before the first is made.
    public long backlogMillis() {
        long fed = fedPts90k;
        long madeUpTo = madePts90k;
        if (fed == Long.MIN_VALUE || madeUpTo == Long.MIN_VALUE) return 0;
        return Math.max(0, (fed - madeUpTo) / 90);
    }

    public long encodeNanosAverage() {
        return encodeNanosAverage;
    }

    public String encoderName() {
        VideoEncoder e = encoder;
        return e == null || e.provider() == null ? "" : e.provider();
    }

    private static String reason(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    // The copy's thread closes the decoder and encoder as it leaves; this waits a little for it, never for long.
    @Override
    public void close() {
        Thread thread;
        synchronized (lock) {
            closed = true;
            waiting.clear();
            waitingBytes = 0;
            lock.notifyAll();
            thread = worker;
        }
        if (thread == null || thread == Thread.currentThread()) return;
        try {
            thread.join(CLOSE_WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record Waiting(VideoAccessUnit unit, long since) {
    }
}
