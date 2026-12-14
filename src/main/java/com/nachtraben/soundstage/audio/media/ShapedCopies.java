package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.api.AudioOption;
import com.nachtraben.soundstage.api.ShapedRequest;
import com.nachtraben.soundstage.api.ShapedSource;
import com.nachtraben.soundstage.api.ShapedStream;
import com.nachtraben.soundstage.audio.video.VideoCapableTrack.PictureRetake;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.SoundCrossover;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.nachtraben.soundstage.core.video.WebMediaLoader;
import com.nachtraben.soundstage.core.video.backend.Plan;
import com.nachtraben.soundstage.Lifetimes;
import com.sedmelluq.discord.lavaplayer.tools.Units;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import dev.armadeus.armaweave.embed.ResourceRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

final class ShapedCopies implements CopyRuns.Source {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final long OPEN_TIMEOUT_SECONDS = 15;
    static final long SOUND_WAIT_MILLIS = 30_000;
    static final int STEREO = 2;
    static final int SURROUND = 6;

    static final long PROGRESS_NANOS = 10_000_000_000L;
    static final long TICK_MILLIS = 1_000;

    interface Playhead {
        long positionMillis();

        boolean paused();
    }

    private static final LifetimeExecutor<ScheduledExecutorService> REPORTS = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Shaped-Report", LifetimeExecutor::scheduled);

    private static final LifetimeExecutor<ThreadPoolExecutor> EXECUTOR = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Shaped", name -> {
                ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(256), DaemonThreads.factory(name));
                pool.allowCoreThreadTimeOut(true);
                return pool;
            });

    // Opens run apart from the reports and closes, so a library server that hangs an open holds up only opens, and a
    // few hung at once refuse the next rather than gather threads.
    private static final LifetimeExecutor<ThreadPoolExecutor> OPENS = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Shaped-Open", name -> new ThreadPoolExecutor(0, 8, 60, TimeUnit.SECONDS,
                    new SynchronousQueue<>(), DaemonThreads.factory(name)));

    private static final LifetimeExecutor<ExecutorService> STANDBY = Lifetimes.SERVER_RUN.executor(
            "Soundstage-Shaped-Sound", name -> Executors.newCachedThreadPool(DaemonThreads.factory(name)));

    // Subtitles never go into the picture: each viewer's own are drawn by their game.
    record Key(int maxHeight, int audioTrack, int maxChannels, int videoKbps, boolean sound) {
        ShapedRequest request() {
            return new ShapedRequest(maxHeight, audioTrack, maxChannels, videoKbps);
        }
    }

    static final class Opened {
        final Key key;
        final ShapedStream stream;
        final HlsReader library;
        final MediaProbe probe;
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicBoolean started = new AtomicBoolean();
        volatile long reportedNanos;
        volatile boolean reportedPaused;

        Opened(Key key, ShapedStream stream, HlsReader library) {
            this.key = key;
            this.stream = stream;
            this.library = library;
            this.probe = library.probe();
        }
    }

    interface Reader {
        HlsReader open(URI url, Map<String, String> headers, int maxHeight, long startMillis, String name)
                throws IOException, InterruptedException;
    }

    // The library's own headers go only to its own server; every fetch is the screened client's, in Java.
    private static final Reader REAL = (url, headers, maxHeight, startMillis, name) -> {
        WebMediaSourceManager web = AddonWebSources.forShapedStream(url, Map.of());
        ResourceRequest request = ResourceRequest.builder(url.toASCIIString(), ResourceRequest.Destination.VIDEO)
                .headers(headers).build();
        WebMediaLoader loader = new WebMediaLoader(web.transport(), web::ask, web.links());
        return HlsReader.open(loader, request, maxHeight, startMillis, SOUND_WAIT_MILLIS);
    };

    private final ShapedSource source;
    private final String identifier;
    private final String describes;
    private final long lengthMillis;
    private final List<AudioOption> audioTracks;
    private final IntSupplier audioTrack;
    private final Reader reader;
    private volatile Playhead playhead;
    private volatile Consumer<HlsReader> opened = stream -> {};
    private ScheduledFuture<?> ticking;
    private Opened current;
    private boolean finished;
    private volatile MediaProbe lastProbe;
    private final SoundCrossover crossover = new SoundCrossover();
    private CompletableFuture<Opened> standby;
    volatile CopyRuns runs;

    ShapedCopies(ShapedSource source, String identifier, String describes, long lengthMillis,
                 List<AudioOption> audioTracks, IntSupplier audioTrack) {
        this(source, identifier, describes, lengthMillis, audioTracks, audioTrack, REAL);
    }

    ShapedCopies(ShapedSource source, String identifier, String describes, long lengthMillis,
                 List<AudioOption> audioTracks, IntSupplier audioTrack, Reader reader) {
        this.source = source;
        this.identifier = identifier;
        this.describes = describes;
        this.lengthMillis = lengthMillis;
        this.audioTracks = audioTracks == null ? List.of() : audioTracks;
        this.audioTrack = audioTrack;
        this.reader = reader;
    }

    void prepare(int maxHeight, boolean surround) throws IOException, InterruptedException {
        Playhead head = playhead;
        ensure(key(maxHeight, surround), head == null ? HlsReader.NO_START : head.positionMillis());
    }

    boolean differs(int audio) {
        synchronized (this) {
            return current != null && current.key.audioTrack() != audio;
        }
    }

    // A retake that gives the picture up for good waits while the film's sound-only stream opens beside the full one.
    PictureRetake retake(PictureRetake asked, boolean pictureGivenUpForGood) {
        long now = System.nanoTime();
        boolean retaking = asked != PictureRetake.NONE;
        Playhead head = playhead;
        long at = head == null ? 0 : Math.max(0, head.positionMillis());
        if (retaking && pictureGivenUpForGood && crossover.pictureGivenUp(now, at)) openStandby(at);
        SoundCrossover.Retake decided = crossover.retake(retaking, now);
        if (crossover.state() == SoundCrossover.State.REFUSED) dropStandby();
        return switch (decided) {
            case HOLD -> PictureRetake.NONE;
            case NOW -> retaking ? asked : PictureRetake.SEEK;
            case AS_ASKED -> asked;
        };
    }

    private void openStandby(long atMillis) {
        Key key;
        synchronized (this) {
            key = finished || current == null ? null : soundKey(current.key.maxChannels());
        }
        if (key == null) {
            crossover.opened(false);
            return;
        }
        CompletableFuture<Opened> opening;
        synchronized (this) {
            opening = CompletableFuture.supplyAsync(() -> {
                try {
                    return open(key, atMillis);
                } catch (IOException e) {
                    throw new CompletionException(e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CompletionException(e);
                }
            }, STANDBY);
            standby = opening;
        }
        opening.whenComplete((stream, failure) -> {
            if (failure != null) {
                LOGGER.info("{} keeps its full stream without its picture; no stream of its sound alone: "
                        + "{}", describes,
                                scrubbed(failure instanceof CompletionException ? failure.getCause() : failure));
            }
            crossover.opened(stream != null);
        });
    }

    private void dropStandby() {
        CompletableFuture<Opened> dropped;
        synchronized (this) {
            dropped = standby;
            standby = null;
        }
        if (dropped != null) dropped.thenAccept(this::closeLater);
    }

    private Key soundKey(int maxChannels) {
        return new Key(0, audioTrack.getAsInt(), maxChannels, 0, true);
    }

    static final int MAX_REOPENS = 2;
    static final long REOPEN_BACKOFF_MILLIS = 500;
    static final long REOPEN_RESET_MILLIS = 30_000;

    private int reopened;

    private Future<?> dropCurrent() {
        Opened last;
        synchronized (this) {
            last = current;
            current = null;
        }
        return closeLater(last);
    }

    private void awaitClosed(Future<?> closing) throws InterruptedException {
        if (closing == null) return;
        try {
            closing.get(OPEN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.debug("{}'s last shaped stream had not closed before the next was asked for", describes);
        }
    }

    void finish() {
        Opened last;
        ScheduledFuture<?> tick;
        synchronized (this) {
            finished = true;
            last = current;
            current = null;
            tick = ticking;
            ticking = null;
        }
        if (tick != null) tick.cancel(false);
        closeLater(last);
        dropStandby();
    }

    // Told each stream as it opens, before its first run starts.
    void onOpen(Consumer<HlsReader> opened) {
        this.opened = opened;
    }

    void playhead(Playhead playhead) {
        this.playhead = playhead;
    }

    void reportStart(long startMillis) {
        Opened opened;
        synchronized (this) {
            opened = current;
            if (opened == null || finished) return;
            if (ticking == null) {
                ticking = REPORTS.use(reports -> reports.scheduleWithFixedDelay(() -> reportTick(System.nanoTime()),
                        TICK_MILLIS, TICK_MILLIS, TimeUnit.MILLISECONDS));
            }
        }
        if (!opened.started.compareAndSet(false, true)) return;
        opened.reportedNanos = System.nanoTime();
        opened.reportedPaused = false;
        tell(() -> source.started(opened.stream, Math.max(0, startMillis)));
    }

    void reportTick(long nowNanos) {
        Opened opened;
        synchronized (this) {
            opened = current;
        }
        Playhead head = playhead;
        if (opened == null || head == null || !opened.started.get() || opened.closed.get()) return;
        boolean paused = head.paused();
        if (paused == opened.reportedPaused && nowNanos - opened.reportedNanos < PROGRESS_NANOS) return;
        opened.reportedPaused = paused;
        opened.reportedNanos = nowNanos;
        long position = Math.max(0, head.positionMillis());
        tell(() -> source.progress(opened.stream, position, paused));
    }

    private void tell(Runnable call) {
        try {
            EXECUTOR.execute(() -> {
                try {
                    call.run();
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.debug("The add-on could not take a playback report for {}: {}", describes,
                            scrubbed(e));
                }
            });
        } catch (RuntimeException e) {
            LOGGER.debug("A playback report for {} was dropped: {}", describes, e.toString());
        }
    }

    private Key key(int maxHeight, boolean surround) {
        int height = Math.max(1, maxHeight);
        return new Key(height, audioTrack.getAsInt(), channels(surround),
                PictureSize.bitrateKbps(height), false);
    }

    private int channels(boolean surround) {
        return surround && chosenChannels() > STEREO ? SURROUND : STEREO;
    }

    private int chosenChannels() {
        int index = audioTrack.getAsInt();
        AudioOption fallback = null;
        for (AudioOption option : audioTracks) {
            if (option == null) continue;
            if (option.index() == index) return option.channels();
            if (fallback == null || option.isDefault()) fallback = option;
        }
        return index < 0 && fallback != null ? fallback.channels() : 0;
    }

    // The stream a run plays from: the playing one when it has the run's shape, else a fresh one from the run's start.
    Opened streamFor(long startMillis, int height, boolean surround, boolean picture)
            throws IOException, InterruptedException {
        if (!picture && crossover.soundRun()) {
            Opened sound = soundStream(startMillis, soundKey(channels(surround)));
            if (sound != null) return sound;
        }
        if (picture && crossover.state() != SoundCrossover.State.FULL) {
            crossover.pictureBack();
            dropStandby();
        }
        return ensure(key(height, surround), startMillis);
    }

    // The run takes the sound-only stream that opened beside the full one, waiting for it while it opens, and the full
    // stream is closed; null when there is none, and the full stream plays on without its picture.
    private Opened soundStream(long startMillis, Key key) throws IOException, InterruptedException {
        CompletableFuture<Opened> waiting;
        synchronized (this) {
            if (finished) throw new IOException("the track has ended");
            if (current != null && current.key.equals(key)) return current;
            waiting = standby;
            standby = null;
        }
        Opened ready = null;
        if (waiting != null) {
            try {
                ready = waiting.get(OPEN_TIMEOUT_SECONDS + SOUND_WAIT_MILLIS / 1_000, TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException e) {
                waiting.thenAccept(this::closeLater);
            }
            if (ready != null && !ready.key.equals(key)) {
                closeLater(ready);
                ready = null;
            }
        } else {
            awaitClosed(dropCurrent());
            try {
                ready = open(key, startMillis);
            } catch (IOException e) {
                LOGGER.info("{} opens its full stream again; no stream of its sound alone: {}", describes,
                        scrubbed(e));
            }
        }
        if (!crossover.took(ready != null)) {
            closeLater(ready);
            return null;
        }
        return use(ready);
    }

    private Opened use(Opened fresh) throws IOException {
        Opened old;
        synchronized (this) {
            if (finished) {
                closeLater(fresh);
                throw new IOException("the track has ended");
            }
            old = current;
            current = fresh;
        }
        closeLater(old);
        if (!fresh.key.sound()) opened.accept(fresh.library);
        return fresh;
    }

    private Opened ensure(Key key, long startMillis) throws IOException, InterruptedException {
        synchronized (this) {
            if (finished) throw new IOException("the track has ended");
            if (current != null && current.key.equals(key)) return current;
        }
        // A library converts each stream on its own: the old one is stopped before another is asked for.
        awaitClosed(dropCurrent());
        Opened fresh = open(key, startMillis);
        return use(fresh);
    }

    private Opened open(Key key, long startMillis) throws IOException, InterruptedException {
        ShapedStream stream;
        CompletableFuture<ShapedStream> opening;
        try {
            opening = CompletableFuture.supplyAsync(() -> {
                try {
                    return key.sound() ? source.openSound(key.request()) : source.open(key.request());
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }, OPENS);
        } catch (RejectedExecutionException e) {
            throw new IOException("the add-on has several shaped streams still opening");
        }
        try {
            stream = opening.get(OPEN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw new IOException("the add-on could not open a shaped stream: " + scrubbed(e.getCause()));
        } catch (TimeoutException e) {
            opening.thenAccept(late -> {
                if (late != null) closeQuietly(late);
            });
            throw new IOException("the add-on took longer than " + OPEN_TIMEOUT_SECONDS + "s to open a shaped stream");
        } catch (InterruptedException e) {
            opening.thenAccept(late -> {
                if (late != null) closeQuietly(late);
            });
            throw e;
        }
        if (stream == null) throw new IOException("the add-on opened no shaped stream");
        URI url = acceptable(stream.url());
        if (url == null) {
            closeQuietly(stream);
            throw new IOException("the shaped stream's address is not http or https");
        }
        HlsReader library;
        try {
            library = reader.open(url, AddonWebSources.clean(stream.headers()), key.maxHeight(), startMillis,
                    describes);
        } catch (IOException | RuntimeException e) {
            closeQuietly(stream);
            // The reader reports an interrupt as an IOException; a stop or skip is not a failure to read.
            if (Thread.currentThread().isInterrupted()) throw interruptedBy(e);
            throw new IOException("the shaped stream could not be read: " + scrubbed(e));
        } catch (InterruptedException e) {
            closeQuietly(stream);
            throw e;
        }
        MediaProbe probe = library.probe();
        if (!probe.hasAudio()) {
            library.close();
            closeQuietly(stream);
            throw new IOException("the shaped stream has no sound");
        }
        if (key.sound()) {
            LOGGER.info("{} opened a stream of its sound alone from {} ms; its sound moves there.",
                    describes, Math.max(0, startMillis));
        } else {
            lastProbe = probe;
            LOGGER.info("{} opened a stream shaped by its library at {}x{} from {}.", describes,
                    probe.hasVideo() ? probe.pictureWidth() : 0, probe.hasVideo() ? probe.videoHeight() : 0,
                    url.getHost());
        }
        return new Opened(key, stream, library);
    }

    static URI acceptable(String raw) {
        if (raw == null) return null;
        try {
            URI url = new URI(raw);
            return WebMediaFetch.isFetchable(url) ? url : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private Future<?> closeLater(Opened opened) {
        if (opened == null || !opened.closed.compareAndSet(false, true)) return null;
        opened.library.close();
        long stoppedAt = -1;
        if (opened.started.get()) {
            Playhead head = playhead;
            stoppedAt = head == null ? 0 : Math.max(0, head.positionMillis());
        }
        return closeQuietly(opened.stream, stoppedAt);
    }

    private void closeQuietly(ShapedStream stream) {
        closeQuietly(stream, -1);
    }

    private Future<?> closeQuietly(ShapedStream stream, long stoppedAt) {
        try {
            Runnable close = () -> {
                if (stoppedAt >= 0) {
                    try {
                        source.stopped(stream, stoppedAt);
                    } catch (RuntimeException | LinkageError e) {
                        LOGGER.debug("The add-on could not take a playback report for {}: {}", describes,
                                scrubbed(e));
                    }
                }
                try {
                    source.close(stream);
                } catch (RuntimeException | LinkageError e) {
                    LOGGER.warn("The add-on could not close a shaped stream of {}: {}", describes,
                            scrubbed(e));
                }
            };
            return EXECUTOR.use(pool -> pool.submit(close));
        } catch (RejectedExecutionException e) {
            // A close the queue cannot take is made here, so the add-on never keeps a stream nobody reads.
            try {
                source.close(stream);
            } catch (RuntimeException | LinkageError failed) {
                LOGGER.warn("A shaped stream of {} could not be closed: {}", describes, scrubbed(failed));
            }
            return null;
        }
    }

    private static InterruptedException interruptedBy(Exception reported) {
        InterruptedException interrupted = new InterruptedException("a stop or skip ended the opening");
        interrupted.initCause(reported);
        return interrupted;
    }

    static String scrubbed(Throwable failure) {
        if (failure == null) return "an unknown failure";
        String text = failure.getClass().getSimpleName()
                + (failure.getMessage() == null ? "" : ": " + failure.getMessage());
        return LogText.withoutUrls(text);
    }

    @Override
    public CopyRun start(long startMillis, CopyRuns.Sizing sizing, boolean surround, boolean picture)
            throws Exception {
        Opened opened = streamFor(startMillis, sizing.formatHeight(), surround, picture);
        reportStart(startMillis);
        MediaProbe probe = opened.probe;
        boolean withPicture = picture && probe.hasVideo();
        CopyRun run = new ModuleRun((from, stopped) -> opened.library.feed(withPicture, from, stopped), describes);
        CopyRuns playing = runs;
        if (withPicture && playing != null && playing.runPassesThrough()) {
            playing.tellPassingThrough(probe.pictureWidth(), probe.videoHeight());
            return run;
        }
        PictureSize.Copy size = withPicture ? sizing.copy(probe.pictureWidth(), probe.videoHeight()) : null;
        return withPicture && playing != null ? playing.copying(this, run, size) : run;
    }

    @Override
    public Passthrough.Decision passthrough() {
        CopyRuns playing = runs;
        MediaProbe probe = lastProbe;
        VideoSink sink = playing == null ? null : playing.videoSink();
        return sink == null || probe == null ? null : sink.passthrough(probe);
    }

    @Override
    public boolean hasSurroundTrack() {
        MediaProbe probe = lastProbe;
        synchronized (this) {
            if (current != null && current.key.maxChannels() == SURROUND) {
                return current.probe.surroundSound().isPresent();
            }
        }
        if (chosenChannels() > STEREO) return true;
        return probe != null && probe.surroundSound().isPresent();
    }

    @Override
    public boolean pictureOptional() {
        return true;
    }

    @Override
    public boolean fromProvider() {
        return true;
    }

    @Override
    public int pictureLines() {
        MediaProbe probe = lastProbe;
        return probe != null && probe.hasVideo() ? probe.videoHeight() : 0;
    }

    @Override
    public Plan.Source planSource() {
        return Plan.Source.of(lastProbe, false);
    }

    @Override
    public boolean hasVideo() {
        MediaProbe probe = lastProbe;
        return probe == null || probe.hasVideo();
    }

    @Override
    public PictureSize.Copy fullSize(PictureSize.Target target, int capHeight) {
        MediaProbe probe = lastProbe;
        if (probe == null || !probe.hasVideo()) return target.copy(0, 0, capHeight);
        return target.copy(probe.pictureWidth(), probe.videoHeight(), capHeight);
    }

    @Override
    public double statedFrameRate() {
        MediaProbe probe = lastProbe;
        return probe != null && probe.videoFrameRate() > 0 ? probe.videoFrameRate() : 0;
    }

    @Override
    public CopyRuns.Next ended(CopyRuns.RunEnd end) throws IOException, InterruptedException {
        long length = lengthMillis > 0 ? lengthMillis : Units.DURATION_MS_UNKNOWN;
        if (end.producedSound()) {
            if (!CopyRuns.stopsShort(length, end.soundEndMillis())) return CopyRuns.Next.END;
            if (end.soundEndMillis() - end.startMillis() >= REOPEN_RESET_MILLIS) reopened = 0;
            if (reopened < MAX_REOPENS) {
                reopened++;
                LOGGER.info("{}'s shaped stream stopped at {} ms of {}; a fresh one is opened from there.",
                        describes, end.soundEndMillis(), length);
                awaitClosed(dropCurrent());
                Thread.sleep(REOPEN_BACKOFF_MILLIS * reopened);
                return CopyRuns.Next.CONTINUE;
            }
            throw new IOException("its shaped stream stopped at " + end.soundEndMillis() + " ms of " + length);
        }
        if (!CopyRuns.stopsShort(length, end.startMillis())) return CopyRuns.Next.END;
        throw new IOException("a copy of its shaped stream from " + end.startMillis() + " ms played nothing");
    }
}
