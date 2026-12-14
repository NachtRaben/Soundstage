package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.media.Codec;
import dev.armadeus.armaweave.media.EncodedChunk;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.Demuxer;
import dev.armadeus.armaweave.media.container.MediaTrack;
import dev.armadeus.armaweave.media.container.ContainerReader;
import dev.armadeus.armaweave.media.container.Mp4Demuxer;
import dev.armadeus.armaweave.media.container.Nanos;
import dev.armadeus.armaweave.media.container.OggDemuxer;
import dev.armadeus.armaweave.media.container.Probe;
import dev.armadeus.armaweave.media.container.WebmDemuxer;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

// One run of a demuxed file: its sound samples and its pictures in time order, the pictures as the relay's units, with
// the timings a TS run reports, so the same stamper and relay take them. Sound blocking on a full buffer paces it.
public final class ModuleFeed implements AutoCloseable {

    // Where the demuxed sound goes: LavaPlayer's decoders in the server, a recorder in tests.
    public interface Sound extends AutoCloseable {
        // The sound goes on from startNanos, or from where the run's sound already reached; the decoder's first sound
        // plays at firstNanos. Silence fills the way to it, and what comes before is dropped.
        void start(long startNanos, long firstNanos) throws InterruptedException;

        // A sample whose decoded sound loses frontNanos before its time and endNanos after its end, as marked.
        void sample(byte[] data, long frontNanos, long endNanos) throws InterruptedException;

        // How much later than its own time a sample's sound comes out of the decoder in use; none unless measured.
        default long delayMillis() {
            return 0;
        }

        // Whether the decoder in use gives no sound for the next packet it is handed: a Vorbis decoder handed none yet
        // only primes the next packet's overlap with it.
        default boolean firstPacketSilent() {
            return false;
        }

        // Decoders write nothing for a hole: the feed hands silence only to the sound it sets up for one.
        default void silence(int millis) throws InterruptedException {
        }

        void flush() throws InterruptedException;

        // The samples from here on are coded with this setup, unlike those before: a stream's part encoded otherwise.
        // A null part is silence from there, for a sound that ends before its picture. The run starts it after.
        default void setup(MediaTrack part) throws IOException, InterruptedException {
        }

        @Override
        void close();
    }

    static final int SILENCE_MILLIS = 20;
    // A sound sample this much later than the one before it ends, or than the playhead for the first, starts after a
    // hole, which is filled with silence; less is the times' rounding or a seek's.
    static final long HOLE_NANOS = 100_000_000L;
    private static final long FILL_NANOS = 1_000_000L;
    private static final long NO_SOUND = Long.MIN_VALUE;
    static final long AHEAD_NANOS = 10_000_000_000L;
    static final long STALL_NANOS = 20_000_000_000L;
    private static final long WAIT_MILLIS = 5;
    // The edit list's shift shows by the first sample shown after zero; an AAC priming fills only the first few.
    static final int EDIT_SAMPLES = 64;

    private final List<ByteSource> sources;
    private final Demuxer pictures;
    private final Demuxer sounds;
    private final MediaTrack video;
    private final MediaTrack audio;
    private final VideoCodec codec;
    private final long startNanos;
    private final AtomicLong clock;
    private final BooleanSupplier stopped;
    private final long silentNanos;
    private final boolean owns;
    // A reader that outlives the run reports its own failures; an empty sample then is that, not the end.
    private final Supplier<String> readerFailure;
    // Matroska's CodecDelay or an Ogg Opus pre-skip: a priming the sound's times keep (declaredNanos).
    private final long declaredNanos;
    private long editedUnits;

    private ModuleFeed(List<ByteSource> sources, Demuxer pictures, Demuxer sounds, MediaTrack video, MediaTrack audio,
                       long startNanos, AtomicLong clock, BooleanSupplier stopped, long declaredNanos) {
        this(sources, pictures, sounds, video, audio, startNanos, clock, stopped, 0, true, () -> null, declaredNanos);
    }

    private ModuleFeed(List<ByteSource> sources, Demuxer pictures, Demuxer sounds, MediaTrack video, MediaTrack audio,
                       long startNanos, AtomicLong clock, BooleanSupplier stopped, long silentNanos, boolean owns,
                       Supplier<String> readerFailure, long declaredNanos) {
        this.declaredNanos = declaredNanos;
        this.silentNanos = silentNanos;
        this.owns = owns;
        this.readerFailure = readerFailure;
        this.sources = sources;
        this.pictures = pictures;
        this.sounds = sounds;
        this.codec = video == null ? null : codec(video.codecId);
        this.video = codec == null ? null : video;
        this.audio = audio;
        this.startNanos = startNanos;
        this.clock = clock;
        this.stopped = stopped;
    }

    // The sound track's index among the file's tracks, or -1 for silence. The feed owns the source; `others`
    // reads the containers the module's own demuxers do not.
    public static ModuleFeed open(ByteSource source, int soundIndex, boolean picture, long startMillis,
                                  BooleanSupplier stopped, ContainerReader others) throws IOException {
        AtomicLong clock = new AtomicLong(Math.max(0, startMillis) * 1_000_000L);
        Demuxer demuxer = null;
        try {
            demuxer = demux(source, clock::get, others);
            MediaTrack audio = soundIndex >= 0 && soundIndex < demuxer.tracks().size()
                    ? demuxer.tracks().get(soundIndex) : null;
            if (audio != null && !audio.isAudio()) throw new IOException("track " + soundIndex + " is not sound");
            return new ModuleFeed(List.of(source), demuxer, demuxer, picture ? demuxer.video : null, audio,
                    clock.get(), clock, stopped, declaredNanos(source, demuxer, audio));
        } catch (IOException | RuntimeException e) {
            SourceFailure kept = kept(List.of(source), e);
            if (demuxer != null) demuxer.close();
            source.close();
            if (kept != null) throw kept;
            throw e;
        }
    }

    // Silence alone to the given end, for a film with no sound played without its picture; durationMillis below
    // zero plays until stopped.
    public static ModuleFeed silent(long durationMillis, long startMillis, BooleanSupplier stopped) {
        AtomicLong clock = new AtomicLong(Math.max(0, startMillis) * 1_000_000L);
        long silentNanos = durationMillis < 0 ? Long.MAX_VALUE : durationMillis * 1_000_000L;
        return new ModuleFeed(List.of(), null, null, null, null, clock.get(), clock, stopped, silentNanos, true,
                () -> null, 0);
    }

    // A run over a reader that outlives it, as a library's stream has: the run seeks it to its start, moves the clock
    // it reads ahead of, and leaves it open. Its sound is its first sound track.
    public static ModuleFeed over(Demuxer demuxer, AtomicLong clock, boolean picture, long startMillis,
                                  BooleanSupplier stopped) {
        clock.set(Math.max(0, startMillis) * 1_000_000L);
        return new ModuleFeed(List.of(), demuxer, demuxer, picture ? demuxer.video : null, demuxer.audio, clock.get(),
                clock, stopped, 0, false, demuxer::failure, 0);
    }

    // A picture and its sound kept apart, as YouTube sends them, on one timeline from zero; picture may be null. The
    // feed owns both sources.
    public static ModuleFeed open(ByteSource picture, ByteSource sound, long startMillis, BooleanSupplier stopped)
            throws IOException {
        AtomicLong clock = new AtomicLong(Math.max(0, startMillis) * 1_000_000L);
        Demuxer pictures = null;
        Demuxer sounds = null;
        try {
            sounds = demux(sound, clock);
            if (sounds.audio == null) throw new IOException("the sound stream has no sound track");
            pictures = picture == null ? null : demux(picture, clock);
            if (pictures != null && pictures.video == null) throw new IOException("the picture stream has no picture");
            List<ByteSource> owned = picture == null ? List.of(sound) : List.of(picture, sound);
            return new ModuleFeed(owned, pictures, sounds, pictures == null ? null : pictures.video, sounds.audio,
                    clock.get(), clock, stopped, declaredNanos(sound, sounds, sounds.audio));
        } catch (IOException | RuntimeException e) {
            SourceFailure kept = kept(picture == null ? List.of(sound) : List.of(picture, sound), e);
            if (pictures != null) pictures.close();
            if (sounds != null) sounds.close();
            if (picture != null) picture.close();
            sound.close();
            if (kept != null) throw kept;
            throw e;
        }
    }

    private static Demuxer demux(ByteSource source, AtomicLong clock) throws IOException {
        return demux(source, clock::get, ContainerReader.NONE);
    }

    // The clock says how far the film has played, which the demuxer reads ahead of; the order is ModuleMedia.read's.
    public static Demuxer demux(ByteSource source, LongSupplier clock, ContainerReader others) throws IOException {
        byte[] head = source.read(0, 12);
        if (Mp4Demuxer.looksLikeMp4(head)) return Mp4Demuxer.open(source, clock);
        if (WebmDemuxer.looksLikeWebm(head)) {
            MatroskaHeader.check(source);
            return WebmDemuxer.open(source, clock);
        }
        SoundFileDemuxer sound = SoundFileDemuxer.open(source);
        if (sound != null) return sound;
        return Probe.open(source, clock, others);
    }

    // The priming a file declares beside its sound's times, which they keep: Matroska's CodecDelay, or for Opus without
    // one its head's pre-skip; an Ogg Opus file's pre-skip. MP4 declares it in its edit list, which the track carries.
    static long declaredNanos(ByteSource source, Demuxer demuxer, MediaTrack audio) throws IOException {
        if (audio == null) return 0;
        if (demuxer instanceof SoundFileDemuxer file) return file.primingNanos();
        long delay = MatroskaHeader.codecDelayNanos(source, audio.id);
        if (delay == 0 && audio.codecId == Codec.OPUS) return ModuleSound.preSkipNanos(audio.config);
        return Math.max(0, delay);
    }

    public static VideoCodec codec(Codec codec) {
        return switch (codec) {
            case AVC -> VideoCodec.H264;
            case HEVC -> VideoCodec.HEVC;
            case AV1 -> VideoCodec.AV1;
            case VP9 -> VideoCodec.VP9;
            default -> null;
        };
    }

    public MediaTrack soundTrack() {
        return audio;
    }

    public long durationNanos() {
        if (sounds == null) return silentNanos;
        return pictures == null || pictures == sounds ? sounds.durationNanos()
                : Math.max(pictures.durationNanos(), sounds.durationNanos());
    }

    // Returns when both tracks have ended or the run is stopped.
    public void run(Sound sound, RunListener listener) throws InterruptedException, IOException {
        for (Demuxer demuxer : demuxers()) {
            // A track not taken is chosen off, or the reader keeps it until its read-ahead limit ends the file.
            demuxer.choose(Codec.Kind.VIDEO, demuxer == pictures ? video : null, startNanos);
            demuxer.choose(Codec.Kind.AUDIO, demuxer == sounds ? audio : null, startNanos);
            demuxer.seek(startNanos);
        }
        want(startNanos + AHEAD_NANOS);
        int vi = -1;
        if (video != null) {
            if (!await(video, 0, startNanos)) return;
            vi = Math.max(0, video.syncAtOrBefore(startNanos));
        }
        int ai = -1;
        long shiftNanos = 0;
        long silenceAt = startNanos;
        long end = Math.max(durationNanos(), 0);
        MediaTrack setup = audio;
        long soundStep = 0;
        long soundAt = NO_SOUND;
        if (audio != null) {
            if (!await(audio, 0, startNanos)) return;
            editedUnits = editUnits(audio);
            ai = audio.firstAtOrAfter(startNanos);
            if (ai > 0 && (ai >= audio.count || audio.ptsNanos(ai) > startNanos)) ai--;
            boolean found = ai >= 0 && ai < audio.count;
            long first = found ? soundNanos(ai) : startNanos;
            if (first - startNanos > HOLE_NANOS) {
                first = startNanos;
                found = false;
            }
            shiftNanos = startNanos - first;
            if (!start(sound, startNanos, first, found ? ai : -1, startNanos)) return;
        } else {
            sound.start(startNanos, startNanos);
        }
        listener.onSoundDelay(sound.delayMillis());
        while (!stopped.getAsBoolean()) {
            long aNext = audio == null ? Long.MAX_VALUE : next(audio, ai, false);
            boolean ended = audio == null || aNext == Long.MAX_VALUE;
            long holeEnd = aNext;
            // Silence where the sound has no sample keeps the rest on the film's time: a late start, a hole, a stop.
            boolean hole = !ended && aNext != WAITING
                    && aNext - silenceAt >= (setup == null ? FILL_NANOS : HOLE_NANOS);
            boolean silent = ended || hole;
            if (hole) {
                aNext = silenceAt;
            } else if (ended) {
                // A sound that ends before its picture goes on as silence, so the pictures keep their pace.
                long last = video == null || video.count == 0 ? 0 : video.lastPtsNanos();
                aNext = silenceAt < (audio == null ? Math.max(end, last) : last) ? silenceAt : Long.MAX_VALUE;
            }
            long vNext = video == null ? Long.MAX_VALUE : next(video, vi, true);
            if (aNext == WAITING || vNext == WAITING) {
                if (!await(aNext == WAITING ? audio : video, aNext == WAITING ? ai : vi, clock.get())) return;
                continue;
            }
            if (aNext == Long.MAX_VALUE && vNext == Long.MAX_VALUE) break;
            if (vNext <= aNext) {
                if (!emitVideo(vi, listener) && endsTrack(pictures, video, vi)) {
                    vi = Integer.MAX_VALUE;
                } else {
                    vi++;
                }
            } else if (!silent) {
                EncodedChunk chunk = sounds.chunk(audio, ai);
                byte[] data = chunk.data();
                if (data.length == 0) {
                    ai = endsTrack(sounds, audio, ai) ? Integer.MAX_VALUE : ai + 1;
                    continue;
                }
                MediaTrack part = sounds.format(audio, ai);
                // A new stream, as a chained Ogg's next link, opens its decoder afresh even with the setup before it.
                if (!sameSetup(part, setup) || sounds.startsStream(audio, ai)) {
                    sound.setup(part);
                    if (!start(sound, aNext, aNext, ai, clock.get())) return;
                    listener.onSoundDelay(sound.delayMillis());
                }
                setup = part;
                listener.onAudio(ninety(aNext + shiftNanos), 1);
                clock.set(aNext);
                want(aNext + AHEAD_NANOS);
                sound.sample(data, chunk.discardStartNanos() + unmarkedFrontNanos(ai), chunk.discardEndNanos());
                // A sample's own length where the container states it, else the step from the one before; a hole's
                // step, or a stated length that spans one, is not a sample's length.
                long stated = audio.durationNanos(ai);
                long length = stated > 0 ? stated : soundAt == NO_SOUND ? 0 : aNext - soundAt;
                if (soundStep == 0 || length - soundStep <= HOLE_NANOS) soundStep = length;
                soundAt = aNext;
                silenceAt = aNext + soundStep;
                ai++;
            } else {
                if (setup != null) {
                    sound.setup(null);
                    sound.start(silenceAt, silenceAt);
                    listener.onSoundDelay(sound.delayMillis());
                    setup = null;
                }
                int millis = hole ? (int) Math.min(SILENCE_MILLIS, (holeEnd - silenceAt) / 1_000_000L) : SILENCE_MILLIS;
                listener.onAudio(ninety(silenceAt + shiftNanos), 1);
                clock.set(silenceAt);
                sound.silence(millis);
                silenceAt += millis * 1_000_000L;
            }
        }
        if (!stopped.getAsBoolean()) sound.flush();
    }

    private static final long WAITING = Long.MIN_VALUE;

    // The time that orders the track's next sample, Long.MAX_VALUE once it has ended, WAITING while it may still come.
    // A reader stops indexing where its file failed to read, so a table that ran out asks why before it ends.
    private long next(MediaTrack track, int i, boolean decodeOrder) throws IOException {
        if (i == Integer.MAX_VALUE || i < 0) return Long.MAX_VALUE;
        if (i >= track.count) {
            if (!of(track).complete()) return WAITING;
            checkSources();
            return Long.MAX_VALUE;
        }
        return decodeOrder ? dtsNanos(track, i) : soundNanos(i);
    }

    // The sound's leading units an MP4 edit list drops: the encoder's priming. The track applies the edit to its times
    // but stops at zero, so it shows as the gap between the first sample shown after zero's stored and shown times.
    static long editUnits(MediaTrack track) {
        int from = track.first(), samples = Math.min(track.count, from + EDIT_SAMPLES);
        for (int i = from; i < samples; i++) {
            long shown = track.ptsNanos(i);
            if (shown <= 0) continue;
            long stored = track.dtsAt(i) + track.ctsAt(i);
            return Math.max(0, stored - Math.floorDiv(shown * track.timescale + 999_999_999L, 1_000_000_000L));
        }
        return 0;
    }

    // A sound sample's time with the file's priming dropped, from its stored time: below zero for the samples the
    // priming fills, which the run decodes and does not play.
    private long soundNanos(int i) {
        if (editedUnits == 0 && declaredNanos == 0) return audio.ptsNanos(i);
        return primedNanos(audio.dtsAt(i) + audio.ctsAt(i), audio.timescale, editedUnits, declaredNanos);
    }

    // A stored time less the edit list's units, then less the declared priming in nanoseconds: a millisecond
    // timescale holds Opus's 6.5 ms only as 6.
    static long primedNanos(long storedUnits, long timescale, long editUnits, long declaredNanos) {
        long units = storedUnits - editUnits;
        return (units >= 0 ? Nanos.of(units, timescale) : -Nanos.of(-units, timescale)) - declaredNanos;
    }

    // A front the reader leaves unmarked: an Ogg link counts its Opus pre-skip out of its times but starts its first
    // sample at the link's start, as a marked front would, so that sample's sound opens with the pre-skip.
    private long unmarkedFrontNanos(int i) {
        if (!(sounds instanceof OggDemuxer) || i != 0 && !sounds.startsStream(audio, i)) return 0;
        MediaTrack part = sounds.format(audio, i);
        return part.codecId == Codec.OPUS ? ModuleSound.preSkipNanos(part.config) : 0;
    }

    // Whether a part's setup decodes as the one before it: an
    // HLS part encoded otherwise needs its decoder opened again.
    static boolean sameSetup(MediaTrack a, MediaTrack b) {
        return a == b || a != null && b != null && a.codecId == b.codecId && a.sampleRate == b.sampleRate
                && a.channels == b.channels && Arrays.equals(a.config, b.config);
    }

    // A sample that comes back empty is the end of its track, unless the file failed to read there or the stream let go
    // of that piece, which is skipped and the track goes on.
    private boolean endsTrack(Demuxer demuxer, MediaTrack track, int i) throws IOException {
        checkSources();
        return !demuxer.missing(track, i);
    }

    // Throws when the file or the stream failed to read.
    private void checkSources() throws IOException {
        String failed = readerFailure.get();
        if (failed != null) throw new SourceFailure(failed);
        SourceFailure kept = kept(sources, null);
        if (kept != null) throw kept;
    }

    // A source that failed to read is why its reader gave up, so its own failure is the one told.
    private static SourceFailure kept(List<ByteSource> sources, Exception seen) {
        for (ByteSource source : sources) {
            IOException failure = source instanceof FailingSource failing ? failing.failure() : null;
            if (failure == null) continue;
            SourceFailure kept = new SourceFailure(failure);
            if (seen != null) kept.addSuppressed(seen);
            return kept;
        }
        return null;
    }

    // Taken as the sound is, so the reader lets its bytes go: an MPEG-TS reader holds every picture never taken, and at
    // its read-ahead limit (162 MiB, minutes of a high-rate film) it ends the film there.
    private boolean emitVideo(int i, RunListener listener) {
        EncodedChunk chunk = pictures.chunk(video, i);
        byte[] unit = chunk.data();
        if (unit.length == 0) return false;
        long pts = ninety(video.ptsNanos(i)), dts = ninety(dtsNanos(video, i));
        listener.onVideo(new VideoAccessUnit(pts, dts, chunk.key(), unit, codec));
        return true;
    }

    private static long dtsNanos(MediaTrack t, int i) {
        return t.ptsNanos(i) - t.ctsAt(i) * 1_000_000_000L / t.timescale;
    }

    // Starts the decoder set up last at the run's time atNanos, its first sound at firstNanos for sample i, if any. One
    // that gives no sound for its first packet starts at the next packet's time. False when the run was stopped.
    private boolean start(Sound sound, long atNanos, long firstNanos, int i, long waitNanos)
            throws InterruptedException, IOException {
        long heard = firstNanos;
        if (i >= 0 && sound.firstPacketSilent()) {
            if (!await(audio, i + 1, waitNanos)) return false;
            if (i + 1 < audio.count) heard += soundNanos(i + 1) - soundNanos(i);
        }
        sound.start(atNanos, heard);
        return true;
    }

    // Waits for sample i, or for the table to reach the time; false when the run was stopped.
    private boolean await(MediaTrack track, int i, long nanos) throws InterruptedException, IOException {
        Demuxer demuxer = of(track);
        long since = System.nanoTime();
        int seen = track.count;
        while (!stopped.getAsBoolean()) {
            int n = track.count;
            if (demuxer.complete() || (i > 0 ? n > i : n > 0 && demuxer.indexedNanos() >= nanos)) return true;
            if (demuxer.failure() != null) throw new IOException(demuxer.failure());
            if (n != seen) {
                seen = n;
                since = System.nanoTime();
            } else if (System.nanoTime() - since > STALL_NANOS) {
                throw new IOException("the file stopped arriving");
            }
            demuxer.want(nanos + AHEAD_NANOS);
            Thread.sleep(WAIT_MILLIS);
        }
        return false;
    }

    static long ninety(long nanos) {
        return Math.floorDiv(nanos * 9, 100_000);
    }

    private Demuxer of(MediaTrack track) {
        return track == video ? pictures : sounds;
    }

    private List<Demuxer> demuxers() {
        if (sounds == null) return List.of();
        return pictures == null || pictures == sounds ? List.of(sounds) : List.of(pictures, sounds);
    }

    // Each demuxer reads ahead to the time, the picture's as well as the sound's when they are apart.
    private void want(long nanos) {
        for (Demuxer demuxer : demuxers()) demuxer.want(nanos);
    }

    @Override
    public void close() {
        if (owns) for (Demuxer demuxer : demuxers()) demuxer.close();
        for (ByteSource source : sources) source.close();
    }
}
