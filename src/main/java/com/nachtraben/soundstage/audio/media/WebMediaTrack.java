package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.ScreenedHttpSource;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.ModuleMedia;
import com.nachtraben.soundstage.core.video.RangedStream;
import com.nachtraben.soundstage.core.video.SilentVideoProbe;
import com.nachtraben.soundstage.core.video.WebFile;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.nachtraben.soundstage.core.video.WebMediaLoader;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDescriptor;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioTrack;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armaweave.embed.ResourceRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

public class WebMediaTrack extends HttpAudioTrack implements CopyTrack {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final Set<String> PICTURE_CONTAINERS = Set.of("mp4", "matroska/webm");

    private enum Waits {
        NOTHING,
        SCREEN,
        PLACE
    }

    private final WebMediaSourceManager sourceManager;
    private final CopyRuns runs;
    private final String describes;
    private volatile boolean throughRuns;
    private volatile boolean copyPlaying;
    private final TrackAudioChoice audio;
    private volatile HlsPass hls;
    private volatile boolean hlsAwaitingScreen;

    WebMediaTrack(AudioTrackInfo trackInfo, MediaContainerDescriptor containerTrackFactory,
                  WebMediaSourceManager sourceManager) {
        this(trackInfo, containerTrackFactory, sourceManager, "web media file from " + host(trackInfo.identifier));
    }

    WebMediaTrack(AudioTrackInfo trackInfo, MediaContainerDescriptor containerTrackFactory,
                  WebMediaSourceManager sourceManager, String describes) {
        super(trackInfo, containerTrackFactory, sourceManager);
        this.sourceManager = sourceManager;
        this.describes = describes;
        this.runs = new CopyRuns(describes, sourceManager.planner());
        this.audio = new TrackAudioChoice(trackInfo.identifier);
    }

    @Override
    public CopyRuns runs() {
        return runs;
    }

    @Override
    public TrackAudioChoice audio() {
        return audio;
    }

    @Override
    public PictureRetake applyAudio() {
        if (!audio.reapply()) return PictureRetake.NONE;
        return copyPlaying ? PictureRetake.SEEK : PictureRetake.REPLAY;
    }

    boolean soundThroughRuns() {
        return SilentVideoProbe.throughRuns(getContainerTrackFactory());
    }

    @Override
    public PictureRetake pictureRetake() {
        if (isHls()) return HlsPass.retake(hls, runs, hlsAwaitingScreen, isSeekable());
        if (soundThroughRuns() || throughRuns) return runs.copyRetake(isSeekable());
        return runs.ownPathRetake(runs.judgePace(), isSeekable(), this::pictureForm);
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        if (isHls()) {
            playHls(executor);
            return;
        }
        if (soundThroughRuns()) {
            playThroughRuns(executor);
            return;
        }
        VideoSink sink = runs.videoSink();
        URI url = url();
        boolean pictureMayCome = sink != null && sink.wantsPicture() && SoundstageConfig.get().enableVideo()
                && !trackInfo.isStream && url != null && mayCarryPicture(getContainerTrackFactory());
        boolean screen = sink != null && sink.wantsPicture() && sink.hasScreens()
                && SoundstageConfig.get().enableVideo();
        boolean languages = audio.wanted() && !trackInfo.isStream && url != null
                && mayCarryPicture(getContainerTrackFactory());
        if (!screen && languages) {
            playLanguages(executor, pictureMayCome ? Waits.SCREEN : Waits.NOTHING);
            return;
        }
        if (!pictureMayCome) {
            playSoundOnly(executor);
            return;
        }
        WebMediaSourceManager.Streaming streaming = source().streaming();
        if (runs.isStopped()) return;
        if (!sink.hasScreens()) {
            runs.awaitScreen();
            ownPath(executor);
            return;
        }
        if (runs.pictureGivenUp()) {
            if (languages) {
                playLanguages(executor, Waits.NOTHING);
            } else {
                playSoundOnly(executor);
            }
            return;
        }
        Throwable failure = null;
        String soundOnly = null;
        Read refused = null;
        WebFile file = null;
        try {
            file = source().file(url, describes);
            Read read = read(streaming, file);
            MediaProbe media = read.media();
            if (runs.isStopped()) return;
            if (media == null) {
                soundOnly = "nothing on this server could read what it holds";
                audio.unread();
            } else if (!media.hasVideo() || !media.hasAudio()) {
                LOGGER.info("{} has {}, so it plays as an ordinary web track.", describes,
                        media.hasVideo() ? "no sound" : "no picture");
            } else {
                Copies copies = new Copies(file, read);
                if (runs.takePlace(copies)) {
                    LOGGER.info("{} plays its picture through the server's media reader.", describes);
                    audio.begin(media.audioChoices());
                    copyPlaying = true;
                    runs.play(executor, copies);
                    return;
                }
                refused = read;
            }
        } catch (Exception | LinkageError e) {
            failure = e;
        } finally {
            if (file != null) file.close();
        }
        if (runs.isStopped()) return;
        if (refused != null && languages) {
            Read probed = refused;
            playLanguages(executor, Waits.PLACE, () -> {
                try (WebFile again = source().file(url, describes)) {
                    return playProbed(executor, again, probed, true);
                }
            });
            return;
        }
        if (refused != null) {
            playOwnPath(executor, Waits.PLACE);
            return;
        }
        if (failure != null) {
            runs.playOnWithoutPicture(executor, failure);
        } else if (soundOnly != null) {
            LOGGER.info("{} plays with sound only: {}.", describes, soundOnly);
        }
        playSoundOnly(executor);
    }

    private record Read(MediaProbe media, ModuleMedia module) {
    }

    // The module's own demuxers, then any other reader; a file the module claims but can't read is unread.
    private Read read(WebMediaSourceManager.Streaming streaming, WebFile file) {
        try {
            ModuleMedia module = streaming.module(file);
            if (module == null) module = streaming.other(file);
            return module == null ? new Read(null, null) : new Read(module.probe(), module);
        } catch (IOException e) {
            LOGGER.warn("{} could not be read: {}", describes, e.getMessage());
            return new Read(null, null);
        }
    }

    boolean isHls() {
        return ScreenedHttpSource.isHls(getContainerTrackFactory());
    }

    // What the file's picture is, for a track waiting for a screen: looked at once, through a file closed after.
    private CopyRuns.Source pictureForm() throws Exception {
        URI url = url();
        if (url == null) return null;
        try (WebFile file = source().file(url, describes)) {
            Read read = read(source().streaming(), file);
            return read.media() == null || !read.media().hasVideo() ? null : new Copies(file, read, false);
        }
    }

    private void playHls(LocalAudioTrackExecutor executor) throws Exception {
        URI url = url();
        if (url == null) {
            throw new FriendlyException("That URL cannot be played.", FriendlyException.Severity.COMMON, null);
        }
        VideoSink sink = runs.videoSink();
        boolean video = sink != null && sink.wantsPicture() && SoundstageConfig.get().enableVideo();
        boolean showing = video && sink.hasScreens();
        hlsAwaitingScreen = video && !showing;
        if (!video) runs.abandonPicture();
        ResourceRequest request = ResourceRequest.builder(ScreenedHttpSource.requestAddress(url),
                ResourceRequest.Destination.VIDEO).build();
        WebMediaLoader loader = source().hlsLoader(url);
        try {
            HlsPass.play("HLS stream from " + host(url.toString()), runs, executor, showing, (chooser, cap) ->
                    HlsReader.open(loader, request, null, chooser, cap, HlsPass.SOUND_WAIT_MILLIS),
                    stream -> hls = stream);
        } catch (Exception e) {
            // A refusal by the server's rules reads to the player as the link's, not as a stream that would not play.
            if (loader.refusal() == null) throw e;
            throw new FriendlyException(loader.refusal(), FriendlyException.Severity.COMMON, e);
        }
    }

    private void playThroughRuns(LocalAudioTrackExecutor executor) throws Exception {
        playThroughRuns(executor, false);
    }

    private boolean playThroughRuns(LocalAudioTrackExecutor executor, boolean languages) throws Exception {
        URI url = url();
        if (url == null) {
            throw new FriendlyException("That URL cannot be played.", FriendlyException.Severity.COMMON, null);
        }
        WebMediaSourceManager.Streaming streaming = source().streaming();
        try (WebFile file = source().file(url, describes)) {
            return playProbed(executor, file, read(streaming, file), languages);
        }
    }

    private boolean playProbed(LocalAudioTrackExecutor executor, WebFile file, Read read,
                               boolean languages) throws Exception {
        WebMediaSourceManager.Streaming streaming = source().streaming();
        MediaProbe media = read.media();
        if (runs.isStopped()) return true;
        if (media == null) {
            LOGGER.warn("Nothing on this server reads {}. {}", describes, LoadFailureMessage.UNPLAYABLE_TYPE_HINT);
            throw new FriendlyException(LoadFailureMessage.UNPLAYABLE_TYPE, FriendlyException.Severity.COMMON, null);
        }
        if (!media.hasVideo() && !media.hasAudio()) {
            throw new FriendlyException("That file has no picture or sound to play.",
                    FriendlyException.Severity.COMMON, null);
        }
        int entries = media.audioEntries().size();
        if (languages && entries < 2) {
            audio.begin(media.audioChoices());
            if (media.hasVideo()) runs.know(new Copies(file, read, false));
            return false;
        }
        if (!media.hasVideo() || !runs.pictureMayCome()) runs.abandonPicture();
        String key = audio.begin(media.audioChoices());
        throughRuns = true;
        copyPlaying = true;
        LOGGER.info("{} plays through {}{}.", describes, "the server's media reader",
                !media.hasAudio() ? " on a silent soundtrack" : entries > 1
                        ? " in " + AudioChoice.logName(key, media.audioChoices())
                        + ", one of its " + entries + " audio tracks" : ", which reads its sound");
        runs.play(executor, new Copies(file, read, true));
        return true;
    }

    private interface Attempt {
        boolean play() throws Exception;
    }

    private void playLanguages(LocalAudioTrackExecutor executor, Waits waits) throws Exception {
        playLanguages(executor, waits, () -> playThroughRuns(executor, true));
    }

    private void playLanguages(LocalAudioTrackExecutor executor, Waits waits, Attempt attempt) throws Exception {
        Throwable failure;
        boolean played;
        try {
            played = attempt.play();
            failure = null;
        } catch (Exception | LinkageError e) {
            played = false;
            failure = e;
        }
        if (played || runs.isStopped()) return;
        if (failure == null) {
            playOwnPath(executor, waits);
            return;
        }
        throughRuns = false;
        copyPlaying = false;
        audio.withdraw();
        runs.playOn(executor, failure, "in the audio track LavaPlayer reads");
        playOwnPath(executor, waits);
    }

    private void playOwnPath(LocalAudioTrackExecutor executor, Waits waits) throws Exception {
        if (waits == Waits.SCREEN) {
            runs.awaitScreen();
            ownPath(executor);
            return;
        }
        if (waits == Waits.PLACE) {
            LOGGER.info("{} plays with sound only for now: this server has no room for another picture "
                    + "yet; its picture comes when there is.", describes);
            runs.awaitPlace();
            runs.noPictureBecause(runs.refusalReason());
        }
        playSoundOnly(executor);
    }

    private void playSoundOnly(LocalAudioTrackExecutor executor) throws Exception {
        runs.abandonPicture();
        ownPath(executor);
    }

    protected WebMediaSourceManager source() {
        return sourceManager;
    }

    protected final String describes() {
        return describes;
    }

    protected final void playCopy(LocalAudioTrackExecutor executor, CopyRuns.Source copies) {
        throughRuns = true;
        copyPlaying = true;
        runs.play(executor, copies);
    }

    protected final void endCopy() {
        throughRuns = false;
        copyPlaying = false;
    }

    protected URI url() {
        return fetchable(trackInfo.identifier);
    }

    // LavaPlayer's own decoding of the file, read through the source's ranged reader.
    protected void ownPath(LocalAudioTrackExecutor executor) throws Exception {
        URI at = url();
        if (at == null) {
            throw new FriendlyException("That URL cannot be played.", FriendlyException.Severity.COMMON, null);
        }
        try (RangedStream stream = source().reader(at).stream()) {
            processDelegate((InternalAudioTrack) getContainerTrackFactory().createTrack(trackInfo, stream), executor);
        } catch (Exception e) {
            // An address the lists refuse while the file plays reads to the player as a refused link.
            if (!refusedByLists(e)) throw e;
            throw new FriendlyException(LoadFailureMessage.REFUSED_LINK, FriendlyException.Severity.COMMON, e);
        }
    }

    @Override
    public void setPosition(long position) {
        runs.seek(position, super::setPosition);
    }

    @Override
    public void stop() {
        runs.stop(super::stop);
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new WebMediaTrack(trackInfo, getContainerTrackFactory(), sourceManager);
    }

    static boolean mayCarryPicture(MediaContainerDescriptor container) {
        return container != null && container.probe != null
                && PICTURE_CONTAINERS.contains(container.probe.getName());
    }

    private static boolean refusedByLists(Throwable failure) {
        for (Throwable at = failure; at != null; at = at.getCause() == at ? null : at.getCause()) {
            if (at instanceof WebMediaFetch.Refused) return true;
        }
        return false;
    }

    // The track's address read once (Link), its user name kept for its reads to send to its own origin alone.
    static URI fetchable(String identifier) {
        Link link = Link.parse(identifier);
        return link == null ? null : URI.create(link.address());
    }

    private static String host(String identifier) {
        try {
            String host = new URI(identifier).getHost();
            return host == null ? "an unnamed host" : host;
        } catch (URISyntaxException | NullPointerException e) {
            return "an unnamed host";
        }
    }

    private final class Copies extends ModuleCopies {
        private final WebFile file;
        private final boolean pictureOptional;

        Copies(WebFile file, Read read) {
            this(file, read, false);
        }

        Copies(WebFile file, Read read, boolean pictureOptional) {
            super(runs, audio, read.module(), describes);
            this.file = file;
            this.pictureOptional = pictureOptional;
        }

        @Override
        CopyRun run(int soundIndex, boolean picture) {
            return source().streaming().moduleRun(file, describes, soundIndex, picture);
        }

        @Override
        public boolean pictureOptional() {
            return pictureOptional;
        }

        @Override
        public boolean resizable() {
            return isSeekable();
        }

        @Override
        public CopyRuns.Next ended(CopyRuns.RunEnd end) throws IOException {
            if (end.producedSound()) {
                if (!CopyRuns.stopsShort(trackInfo.length, end.soundEndMillis())) return CopyRuns.Next.END;
                throw cutShort("its sound stopped at " + end.soundEndMillis() + " ms of " + trackInfo.length);
            }
            if (!CopyRuns.stopsShort(trackInfo.length, end.startMillis())) return CopyRuns.Next.END;
            throw cutShort("a copy from " + end.startMillis() + " ms played nothing");
        }

        // A run cut short because its source's rules refused the address reads to the player as a refused link.
        private IOException cutShort(String why) {
            if (file.refused()) {
                throw new FriendlyException(LoadFailureMessage.REFUSED_LINK, FriendlyException.Severity.COMMON, null);
            }
            return new IOException(why);
        }
    }
}
