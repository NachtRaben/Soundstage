package com.nachtraben.soundstage.core.video;

import dev.armadeus.armaweave.embed.ResourceLoader;
import dev.armadeus.armaweave.embed.ResourceRequest;
import dev.armadeus.armaweave.media.container.Demuxer;
import dev.armadeus.armaweave.media.container.MediaInfo;
import dev.armadeus.armaweave.media.container.MediaTrack;
import dev.armadeus.armaweave.media.hls.HlsDemuxer;
import dev.armadeus.armaweave.media.hls.HlsOptions;
import dev.armadeus.armaweave.media.hls.HlsRendition;
import dev.armadeus.armaweave.media.hls.HlsVariant;
import dev.armadeus.armaweave.webvtt.Cue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

// An HLS stream (a library's, a Twitch channel's, a web playlist) read by the media module's reader through the host's
// loader. One reader serves every run of one opened stream: a run seeks it and moves its clock.
public final class HlsReader implements AutoCloseable {

    // The reader reads this far ahead by itself; Jellyfin puts the first 22 s of some films' sound in their 12th piece.
    static final long SOUND_HORIZON_NANOS = 30_000_000_000L;
    static final long TEXT_PUBLISH_NANOS = 1_000_000_000L;
    private static final long TEXT_WAIT_MILLIS = 250;

    private final Demuxer demuxer;
    private final Map<HlsRendition, Integer> reading = new HashMap<>();
    private volatile boolean closed;
    private final AtomicLong clock;
    private final MediaProbe probe;
    private final HlsVariant variant;

    public HlsReader(Demuxer demuxer, AtomicLong clock, MediaProbe probe) {
        this(demuxer, clock, probe, null);
    }

    private HlsReader(Demuxer demuxer, AtomicLong clock, MediaProbe probe, HlsVariant variant) {
        this.demuxer = demuxer;
        this.clock = clock;
        this.probe = probe;
        this.variant = variant;
    }

    public static final long NO_START = -1;

    // request carries the library's headers; the reader gives them only to the playlist's own origin.
    public static HlsReader open(ResourceLoader loader, ResourceRequest request, int maxHeight, long soundWaitMillis)
            throws IOException, InterruptedException {
        return open(loader, request, maxHeight, NO_START, soundWaitMillis);
    }

    // From startMillis the first piece fetched is the one holding it, so a library starts converting there only.
    public static HlsReader open(ResourceLoader loader, ResourceRequest request, int maxHeight, long startMillis,
                                 long soundWaitMillis) throws IOException, InterruptedException {
        return open(loader, request, null, variants -> chosen(variants, maxHeight), maxHeight, startMillis,
                soundWaitMillis);
    }

    public static HlsReader open(ResourceLoader loader, ResourceRequest request, byte[] playlist,
                                 Function<List<HlsVariant>, HlsVariant> chooser, int capHeight, long soundWaitMillis)
            throws IOException, InterruptedException {
        return open(loader, request, playlist, chooser, capHeight, NO_START, soundWaitMillis);
    }

    // playlist is the master the caller fetched itself, or null for the reader to fetch request's. chooser picks the
    // variant from the master's, which is pinned once open; capHeight bounds the reader's own choice before that.
    public static HlsReader open(ResourceLoader loader, ResourceRequest request, byte[] playlist,
                                 Function<List<HlsVariant>, HlsVariant> chooser, int capHeight, long startMillis,
                                 long soundWaitMillis) throws IOException, InterruptedException {
        long startNanos = startMillis > 0 ? startMillis * 1_000_000L : Demuxer.NO_START;
        AtomicLong clock = new AtomicLong(Math.max(0, startMillis) * 1_000_000L);
        HlsOptions options = HlsOptions.builder()
                .variantChooser(variants -> {
                    HlsVariant chosen = chooser.apply(variants);
                    return chosen != null ? chosen : variants.get(0);
                })
                .capToSize(capHeight > 0 ? (capHeight * 16 + 8) / 9 : 0, Math.max(0, capHeight))
                .build();
        HlsDemuxer demuxer = HlsDemuxer.open(loader, request, playlist, null, options, HlsReader::decodes, clock::get,
                startNanos);
        try {
            HlsVariant playing = demuxer.variant();
            if (playing != null) demuxer.pinVariant(playing.index());
            // A live playlist is reloaded only once the reader is paced.
            if (demuxer.live()) demuxer.pace(true);
            awaitSound(demuxer, startNanos == Demuxer.NO_START ? demuxer.startNanos() : startNanos, soundWaitMillis);
            return new HlsReader(demuxer, clock, probe(demuxer, playing), playing);
        } catch (RuntimeException | InterruptedException e) {
            demuxer.close();
            throw e;
        }
    }

    // The length of an ended playlist, from the playlist alone; -1 for a live one, which has no end to skip to.
    public static long endedLengthMillis(ResourceLoader loader, ResourceRequest request)
            throws IOException, InterruptedException {
        try (HlsReader stream = open(loader, request, null, TwitchVariants::soundOnly, 0, NO_START, 0)) {
            return stream.live() ? -1 : stream.probe().durationMillis();
        }
    }

    // The tallest variant no taller than the screens ask for, else the shortest; null where none states its size.
    static HlsVariant chosen(List<HlsVariant> variants, int maxHeight) {
        HlsVariant fits = null;
        HlsVariant shortest = null;
        for (HlsVariant v : variants) {
            if (v.height() <= 0) continue;
            if (shortest == null || v.height() < shortest.height()) shortest = v;
            if (v.height() > maxHeight) continue;
            if (fits == null || v.height() > fits.height()
                    || v.height() == fits.height() && v.bandwidth() > fits.bandwidth()) {
                fits = v;
            }
        }
        return fits != null ? fits : shortest;
    }

    // Pictures go to the viewers, who decode these; the server decodes the sound.
    static boolean decodes(String codec) {
        String c = codec.toLowerCase(Locale.ROOT);
        return c.startsWith("avc1") || c.startsWith("avc3") || c.startsWith("hvc1") || c.startsWith("hev1")
                || c.startsWith("av01") || c.startsWith("vp09") || c.startsWith("mp4a") || c.startsWith("ac-3")
                || c.startsWith("ec-3") || c.startsWith("opus");
    }

    // A sound track is named by its first frame, so a stream whose sound comes late names it only then.
    static void awaitSound(Demuxer demuxer, long fromNanos, long waitMillis) throws InterruptedException {
        Object grew = new Object();
        demuxer.onGrow(() -> {
            synchronized (grew) {
                grew.notifyAll();
            }
        });
        try {
            long until = System.nanoTime() + waitMillis * 1_000_000L;
            long horizon = fromNanos + SOUND_HORIZON_NANOS;
            synchronized (grew) {
                while (demuxer.audio == null && !demuxer.complete() && demuxer.failure() == null
                        && demuxer.indexedNanos() < horizon) {
                    long left = until - System.nanoTime();
                    if (left <= 0) return;
                    grew.wait(Math.max(1, left / 1_000_000));
                }
            }
        } finally {
            demuxer.onGrow(null);
        }
    }

    static MediaProbe probe(Demuxer demuxer, HlsVariant variant) {
        long nanos = demuxer.live() ? 0 : demuxer.durationNanos();
        long bytes = variant == null || nanos <= 0 ? 0 : variant.bandwidth() / 8 * Math.max(1, nanos / 1_000_000_000L);
        List<MediaTrack> tracks = List.copyOf(demuxer.tracks());
        return ModuleMedia.probe(MediaInfo.of("hls", nanos, tracks), bytes);
    }

    public MediaProbe probe() {
        return probe;
    }

    // The variant pinned at open, null for a media playlist opened directly.
    public HlsVariant variant() {
        return variant;
    }

    public boolean live() {
        return demuxer != null && demuxer.live();
    }

    // Where a live run starts: on its first, the reader's live start (its hold-back from the edge); after
    // that where the last run's sound reached, or the window's start once that has slid out of it.
    public long liveStartMillis(boolean first) {
        long at = first ? demuxer.startNanos() : Math.max(clock.get(), demuxer.seekableStartNanos());
        return at / 1_000_000L;
    }

    public String failure() {
        return demuxer == null ? null : demuxer.failure();
    }

    // A run from startMillis on the reader's timeline over this stream's reader, which the run leaves open.
    public ModuleFeed feed(boolean picture, long startMillis, BooleanSupplier stopped) {
        return ModuleFeed.over(demuxer, clock, picture, startMillis, stopped);
    }

    // The stream's text tracks (its subtitle renditions) in the master playlist's order; none for a media playlist.
    public List<HlsRendition> textTracks() {
        return demuxer instanceof HlsDemuxer hls ? hls.textRenditions() : List.of();
    }

    // Reads one text track from where the stream plays, handing on its cues as they change, until no longer wanted or
    // the stream closes. The reader fetches its pieces only while someone reads it.
    public void readText(int index, BooleanSupplier wanted, Consumer<CueTrack> publish) throws InterruptedException {
        if (!(demuxer instanceof HlsDemuxer hls)) return;
        List<HlsRendition> tracks = hls.textRenditions();
        if (index < 0 || index >= tracks.size()) return;
        HlsRendition track = tracks.get(index);
        if (!turnText(hls, track, true)) return;
        try {
            List<Cue> handed = null;
            long published = System.nanoTime() - TEXT_PUBLISH_NANOS;
            while (!closed && wanted.getAsBoolean()) {
                List<Cue> now = hls.cues(track);
                long at = System.nanoTime();
                if (now != handed && at - published >= TEXT_PUBLISH_NANOS) {
                    handed = now;
                    published = at;
                    publish.accept(new CueTrack(cues(now)));
                }
                Thread.sleep(TEXT_WAIT_MILLIS);
            }
        } finally {
            turnText(hls, track, false);
        }
    }

    public String textFailure(int index) {
        if (!(demuxer instanceof HlsDemuxer hls)) return null;
        List<HlsRendition> tracks = hls.textRenditions();
        return index < 0 || index >= tracks.size() ? null : hls.textFailure(tracks.get(index));
    }

    // Two runs may read the same track while one winds down; the track stops loading when the last stops.
    private synchronized boolean turnText(HlsDemuxer hls, HlsRendition track, boolean on) {
        int readers = reading.getOrDefault(track, 0);
        if (on) {
            if (readers == 0 && !hls.loadText(track, true)) return false;
            reading.put(track, readers + 1);
            return true;
        }
        if (readers > 1) {
            reading.put(track, readers - 1);
        } else {
            reading.remove(track);
            if (!closed) hls.loadText(track, false);
        }
        return false;
    }

    // Times are already on the stream's own timeline; a cue's inner timestamps are not, so they reveal nothing.
    static List<SubtitleCue> cues(List<Cue> from) {
        List<SubtitleCue> out = new ArrayList<>(Math.min(from.size(), CueParser.MAX_CUES));
        for (Cue cue : from) {
            if (out.size() >= CueParser.MAX_CUES) break;
            SubtitleCue made = CueParser.cue(Math.round(cue.start() * 1000), Math.round(cue.end() * 1000), cue.text(),
                    false);
            if (made != null) out.add(made);
        }
        out.sort(Comparator.comparingLong(SubtitleCue::startMs));
        return out;
    }

    @Override
    public void close() {
        closed = true;
        if (demuxer != null) demuxer.close();
    }
}
