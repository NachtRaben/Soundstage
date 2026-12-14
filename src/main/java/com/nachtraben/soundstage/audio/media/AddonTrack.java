package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.api.AudioOption;
import com.nachtraben.soundstage.api.ExternalSubtitle;
import com.nachtraben.soundstage.api.PictureSubtitle;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.Resolved;
import com.nachtraben.soundstage.api.ShapedSource;
import com.nachtraben.soundstage.audio.video.SubtitlePool;
import com.nachtraben.soundstage.audio.video.SubtitleSource;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.CueParser;
import com.nachtraben.soundstage.core.video.CueSink;
import com.nachtraben.soundstage.core.video.CueTrack;
import com.nachtraben.soundstage.core.video.CuedBlocks;
import com.nachtraben.soundstage.core.video.CuedFile;
import com.nachtraben.soundstage.core.video.FetchTally;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.RangedSource;
import com.nachtraben.soundstage.core.video.StreamTexts;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.core.video.SubtitleCue;
import com.nachtraben.soundstage.core.video.SubtitleReader;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDescriptor;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armaweave.media.hls.HlsRendition;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class AddonTrack extends WebMediaTrack {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final int MAX_SUBTITLE_BYTES = 4 * 1024 * 1024;
    static final int MAX_SUBTITLES = 32;
    static final int MAX_AUDIO_TRACKS = 32;

    private final AddonSourceManager addons;
    private volatile Resolved resolved;
    private volatile WebMediaSourceManager source;
    private volatile URI url;
    private volatile ShapedCopies shaped;
    // Every picture subtitle request and byte this play makes of the library; the film's header and Cues, read once.
    private final FetchTally subtitleTally = new FetchTally(FILM_SUBTITLE_BYTES, FILM_SUBTITLE_REQUESTS);
    private final CuedFile libraryFile = new CuedFile(SubtitlePool.BUDGET);

    AddonTrack(AudioTrackInfo info, MediaContainerDescriptor container, AddonSourceManager addons,
               WebMediaSourceManager source, Resolved resolved) {
        super(info, container, source, "library item " + info.identifier);
        this.addons = addons;
        this.source = source;
        this.resolved = resolved;
        this.url = resolved == null ? null : AddonSourceManager.urlOf(resolved);
    }

    @Override
    public AudioSourceManager getSourceManager() {
        return addons;
    }

    @Override
    protected WebMediaSourceManager source() {
        return source;
    }

    @Override
    protected URI url() {
        return url;
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        try {
            playResolved(executor);
        } finally {
            endPlay();
        }
    }

    // The play's kept Cues are given back, and its subtitles' fetches tried again are told in one line.
    private void endPlay() {
        libraryFile.close();
        int retries = subtitleTally.retries();
        if (retries > 0) {
            LOGGER.info("The subtitles of {} tried a fetch again {} times; the last had failed with: {}",
                    describes(), retries, LogText.withoutUrls(subtitleTally.lastRetry()));
        }
    }

    private void playResolved(LocalAudioTrackExecutor executor) throws Exception {
        if (resolved == null || url == null) {
            Resolved fresh = AddonSourceManager.resolve(trackInfo.identifier, Requester.server());
            URI freshUrl = AddonSourceManager.urlOf(fresh);
            if (freshUrl == null) {
                throw new FriendlyException("That library item can no longer be played.",
                        FriendlyException.Severity.COMMON, null);
            }
            source = AddonWebSources.forOrigin(freshUrl, AddonFetch.of(fresh), fresh.ownerConfigured());
            url = freshUrl;
            resolved = fresh;
            AddonSourceManager.registerArtwork(fresh, freshUrl, trackInfo.identifier);
        }
        boolean shapedNow = shapedWanted();
        offerSubtitles(null, shapedNow);
        if (shapedNow && playShaped(executor)) return;
        if (shapedNow) offerSubtitles(null, false);
        super.process(executor);
    }

    @Override
    public PictureRetake pictureRetake() {
        ShapedCopies playing = shaped;
        if (playing != null && playing.differs(audioIndex())) return PictureRetake.SEEK;
        PictureRetake asked = super.pictureRetake();
        return playing == null ? asked : playing.retake(asked, runs().pictureGivenUpForGood());
    }

    private boolean shapedWanted() throws InterruptedException {
        Resolved now = resolved;
        if (now == null || now.shaped().isEmpty() || !now.ownerConfigured() || trackInfo.isStream) return false;
        VideoSink sink = runs().videoSink();
        if (sink == null || !sink.wantsPicture() || !sink.hasScreens() || !SoundstageConfig.get().enableVideo()) {
            return false;
        }
        return !runs().pictureGivenUp();
    }

    private boolean playShaped(LocalAudioTrackExecutor executor) throws Exception {
        Resolved now = resolved;
        ShapedSource from = now.shaped().orElseThrow();
        List<AudioChoice.Entry> entries = audioEntries(now.audioTracks());
        if (!entries.isEmpty()) audio().begin(entries);
        ShapedCopies copies = new ShapedCopies(from, trackInfo.identifier, describes(), trackInfo.length,
                now.audioTracks(), this::audioIndex);
        copies.runs = runs();
        copies.onOpen(stream -> offerSubtitles(stream, false));
        copies.playhead(new ShapedCopies.Playhead() {
            @Override
            public long positionMillis() {
                return getPosition();
            }

            @Override
            public boolean paused() {
                VideoSink sink = runs().videoSink();
                return sink != null && sink.paused();
            }
        });
        try {
            copies.prepare(runs().formatHeight(), runs().surroundWanted());
        } catch (IOException | InterruptedException e) {
            copies.finish();
            if (!entries.isEmpty()) audio().withdraw();
            if (e instanceof InterruptedException) throw e;
            LOGGER.warn("{} plays from its own file: {}", describes(), ShapedCopies.scrubbed(e));
            return false;
        }
        if (runs().isStopped()) {
            copies.finish();
            return true;
        }
        LOGGER.info("{} plays a stream its library shapes to the displays.", describes());
        shaped = copies;
        Throwable failure;
        try {
            playCopy(executor, copies);
            return true;
        } catch (Exception | LinkageError e) {
            failure = e;
        } finally {
            shaped = null;
            copies.finish();
        }
        if (runs().isStopped()) return true;
        endCopy();
        if (!entries.isEmpty()) audio().withdraw();
        runs().playOn(executor, failure, "from its own file");
        return false;
    }

    int audioIndex() {
        return optionIndex(audio().key(), AUDIO_PREFIX);
    }

    static final String AUDIO_PREFIX = "p:";
    static final String PICTURE_PREFIX = "g:";
    // A film's whole picture track is tens of megabytes; seeking about may read some of it twice, never without end.
    static final long FILM_SUBTITLE_BYTES = 128L * 1024 * 1024;
    // A whole film's picture track asks for a few thousand blocks; this is several such tracks.
    static final long FILM_SUBTITLE_REQUESTS = 65_536;

    static List<AudioChoice.Entry> audioEntries(List<AudioOption> options) {
        List<AudioChoice.Entry> entries = new ArrayList<>();
        if (options == null) return entries;
        Set<String> seen = new HashSet<>();
        Set<Integer> indexes = new HashSet<>();
        for (AudioOption option : options) {
            if (option == null || option.index() < 0 || !indexes.add(option.index())) continue;
            if (entries.size() >= MAX_AUDIO_TRACKS) break;
            String tag = AudioChoice.languageTag(option.language());
            boolean perTrack = tag == null || !seen.add(tag);
            String label = AudioChoice.mediaLabel(tag, option.title(), AudioChoice.Kind.MAIN, option.channels());
            entries.add(new AudioChoice.Entry(AUDIO_PREFIX + option.index(), label, tag, perTrack,
                    option.isDefault()));
        }
        return entries;
    }

    static int optionIndex(String key, String prefix) {
        if (key == null || !key.startsWith(prefix)) return -1;
        try {
            int index = Integer.parseInt(key.substring(prefix.length()));
            return index < 0 ? -1 : index;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new AddonTrack(trackInfo, getContainerTrackFactory(), addons, source, resolved);
    }

    // stream: a shaped stream just opened, whose own text tracks stand in for the library's files when it has any.
    // opening: one is about to open, so only the picture tracks, read from the film's own file, are offered yet.
    private void offerSubtitles(@Nullable HlsReader stream, boolean opening) {
        VideoSink sink = runs().videoSink();
        Resolved now = resolved;
        if (sink == null || now == null) return;
        List<PictureSubtitle> pictures = now.ownerConfigured() ? pictureSubtitles(now.pictureSubtitles()) : List.of();
        List<HlsRendition> texts = stream == null ? List.of() : stream.textTracks();
        Offered offered = !texts.isEmpty() ? streamTexts(stream, texts, pictures)
                : files(opening ? List.of() : usable(now), pictures);
        if (stream == null && offered.options.isEmpty()) return;
        sink.subtitleSource(offered);
    }

    private static List<ExternalSubtitle> usable(Resolved now) {
        List<ExternalSubtitle> usable = new ArrayList<>();
        if (now.subtitles() == null) return usable;
        for (ExternalSubtitle subtitle : now.subtitles()) {
            if (usable.size() >= MAX_SUBTITLES) break;
            if (subtitle != null && AddonSourceManager.fetchable(subtitle.url()) != null) usable.add(subtitle);
        }
        return usable;
    }

    // Text tracks, then the library's picture tracks, each chosen by a viewer for themselves.
    private abstract class Offered implements SubtitleSource {
        final List<SubtitleChoice.Option> options;
        final List<PictureSubtitle> pictures;

        Offered(List<SubtitleChoice.Option> texts, List<PictureSubtitle> pictures) {
            List<SubtitleChoice.Option> all = new ArrayList<>(texts);
            for (PictureSubtitle picture : pictures) {
                all.add(new SubtitleChoice.Option(PICTURE_PREFIX + picture.index(), label(picture)));
            }
            this.options = all;
            this.pictures = pictures;
        }

        @Override
        public List<SubtitleChoice.Option> options() {
            return options;
        }

        // A picture track is read from the film's own file, whichever stream or text tracks come and go.
        @Override
        public boolean lasts(String key) {
            return key != null && key.startsWith(PICTURE_PREFIX);
        }

        @Override
        public void extract(String key, CueSink deliver, BooleanSupplier wanted) {
            if (key == null || runs().isStopped() || !wanted.getAsBoolean()) return;
            BooleanSupplier stillWanted = () -> !runs().isStopped() && wanted.getAsBoolean();
            if (!key.startsWith(PICTURE_PREFIX)) {
                extractText(key, deliver, stillWanted);
                return;
            }
            int index = optionIndex(key, PICTURE_PREFIX);
            for (PictureSubtitle picture : pictures) {
                if (picture.index() == index) {
                    readPictures(index, deliver, stillWanted);
                    return;
                }
            }
        }

        abstract void extractText(String key, CueSink deliver, BooleanSupplier wanted);
    }

    private Offered files(List<ExternalSubtitle> usable, List<PictureSubtitle> pictures) {
        List<SubtitleChoice.Option> options = new ArrayList<>();
        for (int i = 0; i < usable.size(); i++) {
            options.add(new SubtitleChoice.Option(key(i), label(usable.get(i))));
        }
        URI mediaUrl = url;
        boolean trusted = resolved.ownerConfigured();
        return new Offered(options, pictures) {
            @Override
            public String autoKey(String playerLanguage) {
                return AddonTrack.autoKey(usable, pictures, playerLanguage);
            }

            @Override
            void extractText(String key, CueSink deliver, BooleanSupplier wanted) {
                int index = indexOf(key);
                if (index < 0 || index >= usable.size()) return;
                try {
                    CueTrack cues = fetch(usable.get(index), mediaUrl, trusted, wanted, problemLog());
                    if (!cues.cues().isEmpty() && wanted.getAsBoolean()) deliver.accept(cues);
                } catch (IOException | RuntimeException e) {
                    if (!wanted.getAsBoolean()) return;
                    LOGGER.warn("A subtitle track of {} could not be read: {}", trackInfo.identifier,
                            e.getMessage());
                }
            }
        };
    }

    // The stream's text tracks, read by its own reader from where it plays (keys t:<n>, in the playlist's order).
    private Offered streamTexts(HlsReader stream, List<HlsRendition> texts, List<PictureSubtitle> pictures) {
        List<HlsRendition> offered = texts.size() > MAX_SUBTITLES ? texts.subList(0, MAX_SUBTITLES) : texts;
        return new Offered(StreamTexts.options(offered), pictures) {
            @Override
            public String autoKey(String playerLanguage) {
                String text = StreamTexts.autoKey(offered, playerLanguage);
                return text != null ? text : AddonTrack.autoKey(List.of(), pictures, playerLanguage);
            }

            @Override
            void extractText(String key, CueSink deliver, BooleanSupplier wanted) {
                int index = StreamTexts.indexOf(key);
                if (index < 0 || index >= offered.size()) return;
                try {
                    stream.readText(index, wanted, deliver);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                String failure = stream.textFailure(index);
                if (failure != null && wanted.getAsBoolean()) {
                    LOGGER.warn("A subtitle track of {} could not be read: {}", trackInfo.identifier,
                            LogText.withoutUrls(failure));
                }
            }
        };
    }

    // One line for each reason a track's cues are skipped; the rest are counted, not logged.
    private Consumer<String> problemLog() {
        Set<String> problems = ConcurrentHashMap.newKeySet();
        return reason -> {
            if (problems.add(reason)) {
                LOGGER.info("{} has subtitles this mod skips: {}. Later ones are counted, not logged.",
                        describes(), reason);
            }
        };
    }

    // A picture track read from the film's own file through its Cues, a block at a time, from the library's host alone.
    private void readPictures(int index, CueSink deliver, BooleanSupplier wanted) {
        URI file = url;
        WebMediaSourceManager via = source;
        if (via == null || file == null) return;
        RangedSource ranged = new RangedSource(RangedSource.http(via.transport(), file, via.ask(file)),
                RangedSource.Limits.LIBRARY, subtitleTally, wanted);
        try {
            new SubtitleReader(new CuedBlocks(libraryFile, ranged, index, true), problemLog())
                    .run(this::getPosition, wanted, deliver);
        } catch (IOException e) {
            if (wanted.getAsBoolean()) {
                LOGGER.warn("The picture subtitles of {} could not be read: {}", describes(),
                        LogText.withoutUrls(e.getMessage()));
                if (ranged.fetchFailed()) deliver.endedEarly();
            }
        } catch (RuntimeException e) {
            LOGGER.warn("The picture subtitles of {} stopped: {}", describes(), e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            LOGGER.info("{} fetched {} KiB of picture subtitles in {} requests.", describes(),
                    ranged.fetchedBytes() / 1024, ranged.requests());
        }
    }

    static List<PictureSubtitle> pictureSubtitles(List<PictureSubtitle> offered) {
        List<PictureSubtitle> kept = new ArrayList<>();
        if (offered == null) return kept;
        Set<Integer> indexes = new HashSet<>();
        for (PictureSubtitle picture : offered) {
            if (kept.size() >= MAX_SUBTITLES) break;
            if (picture != null && picture.index() >= 0 && indexes.add(picture.index())) kept.add(picture);
        }
        return kept;
    }

    // Auto as for any film: the viewer's language, then the flagged default; text tracks come before picture tracks.
    static String autoKey(List<ExternalSubtitle> texts, List<PictureSubtitle> pictures, String playerLanguage) {
        int n = texts.size();
        return SubtitleChoice.autoIndex(n + pictures.size(),
                        i -> i < n ? texts.get(i).language() : pictures.get(i - n).language(),
                        i -> i < n ? texts.get(i).isDefault() : pictures.get(i - n).isDefault(),
                        i -> i < n ? texts.get(i).forced() : pictures.get(i - n).forced(), playerLanguage)
                .map(i -> i < n ? key(i) : PICTURE_PREFIX + pictures.get(i - n).index()).orElse(null);
    }

    static String label(PictureSubtitle picture) {
        return SubtitleChoice.mediaLabel(picture.language(), picture.title(), picture.forced());
    }

    static String key(int index) {
        return "x:" + index;
    }

    static int indexOf(String key) {
        if (key == null || !key.startsWith("x:")) return -1;
        try {
            return Integer.parseInt(key.substring(2));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String label(ExternalSubtitle subtitle) {
        return SubtitleChoice.mediaLabel(subtitle.language(), subtitle.title(), subtitle.forced());
    }

    static final long FETCH_NANOS = 60_000_000_000L;

    private static CueTrack fetch(ExternalSubtitle subtitle, URI mediaUrl, boolean mediaTrusted,
                                  BooleanSupplier wanted, Consumer<String> problem) throws IOException {
        URI at = AddonSourceManager.fetchable(subtitle.url());
        if (at == null) throw new IOException("its address is not http or https");
        AddonWebSources.Origin origin = AddonWebSources.Origin.of(at);
        boolean trusted = mediaTrusted && origin != null && origin.equals(AddonWebSources.Origin.of(mediaUrl));
        AddonFetch fetch = AddonFetch.headers(subtitle.headers());
        WebMediaSourceManager source = trusted ? AddonWebSources.forLibraryFile(at, fetch)
                : AddonWebSources.forOrigin(at, fetch, false);
        WebMediaFetch.Body body = source.reader(at).open(0, -1);
        String text;
        try {
            text = new String(readBounded(body.stream(), System.nanoTime() + FETCH_NANOS, wanted),
                    StandardCharsets.UTF_8);
        } finally {
            body.close();
        }
        return new CueTrack(parse(text, problem));
    }

    static List<SubtitleCue> parse(String text, Consumer<String> problem) {
        String head = text.startsWith("\uFEFF") ? text.substring(1) : text;
        return head.stripLeading().startsWith("WEBVTT") ? CueParser.parseWebVtt(head, problem)
                : CueParser.parseSrt(head, problem);
    }

    // A host that trickles its file would hold a subtitle thread for as long as it liked; a minute is plenty.
    static byte[] readBounded(InputStream in, long deadlineNanos, BooleanSupplier wanted) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) >= 0; ) {
            if (System.nanoTime() - deadlineNanos > 0) throw new IOException("it took over a minute to fetch");
            if (!wanted.getAsBoolean()) throw new IOException("it is no longer wanted");
            if (out.size() + n > MAX_SUBTITLE_BYTES) {
                throw new IOException("it is larger than " + MAX_SUBTITLE_BYTES + " bytes");
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
