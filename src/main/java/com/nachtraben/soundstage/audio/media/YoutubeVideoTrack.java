package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.SubtitleSource;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.core.CurrentSource;
import com.nachtraben.soundstage.core.video.CueSink;
import com.nachtraben.soundstage.core.video.CueTrack;
import com.nachtraben.soundstage.core.video.Lasting;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.PassWatch;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureRoom;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.SourceFailure;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.VideoColour;
import com.nachtraben.soundstage.core.video.VideoStream;
import com.nachtraben.soundstage.core.video.YoutubeAudioTracks;
import com.nachtraben.soundstage.core.video.YoutubeCaptions;
import com.nachtraben.soundstage.core.video.YoutubeFiles;
import com.nachtraben.soundstage.core.video.YoutubeStreams;
import com.nachtraben.soundstage.core.video.backend.Plan;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.track.YoutubeAudioTrack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

public final class YoutubeVideoTrack extends YoutubeAudioTrack implements CopyTrack {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final int MAX_RESOLUTIONS = 8;

    private final YoutubeVideoSourceManager sourceManager;
    private final CopyRuns runs;
    private final TrackAudioChoice audio;
    // What this video may be sent in: only ever narrowed while it plays, so a viewer who can't show a codec moves the
    // room down at once, and it comes back up only with the next video.
    private volatile Set<VideoCodec> allowed;
    private volatile long maxBits;
    private volatile boolean roomChanged;
    private volatile YoutubeStreams.Streams playing;
    // The clients whose streams failed this video part-way; each later resolve passes over them.
    private final Set<String> failedClients = ConcurrentHashMap.newKeySet();
    private final Lasting bitsOver = new Lasting(PassWatch.HOLD_NANOS);
    // The source in place as this track's run began: a change of clients or cipher service reaches a queued or looping
    // video at its next run, while a run already going keeps what it has. A track instance runs once.
    private volatile YoutubeAudioSourceManager source;
    private volatile FriendlyException endedBy;

    YoutubeVideoTrack(AudioTrackInfo trackInfo, YoutubeVideoSourceManager sourceManager) {
        super(trackInfo, sourceManager);
        this.sourceManager = sourceManager;
        this.source = sourceManager;
        this.runs = new CopyRuns("YouTube video " + trackInfo.identifier, ServerEncoders.PLANNER);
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
        return audio.reapply() ? PictureRetake.REPLAY : PictureRetake.NONE;
    }

    private YoutubeAudioTracks.Track offer(List<YoutubeAudioTracks.Track> tracks) {
        if (tracks.size() < 2) return null;
        String key = audio.begin(YoutubeAudioTracks.choices(tracks));
        YoutubeAudioTracks.Track chosen = YoutubeAudioTracks.byKey(tracks, key).orElse(null);
        if (chosen == null || chosen.original()) return null;
        LOGGER.info("YouTube video {} plays its {} audio, one of {} tracks.", trackInfo.identifier,
                chosen.label(), tracks.size());
        return chosen;
    }

    private void playDub(LocalAudioTrackExecutor executor, YoutubeVideoSourceManager.Streaming streaming,
                         YoutubeAudioTracks.Track dub) throws Exception {
        YoutubeStreams.Streams streams;
        try {
            streams = streaming.resolveSound(source, trackInfo.identifier, runs.surroundWanted(), dub,
                    failedClients);
        } catch (IOException e) {
            if (runs.isStopped()) return;
            LOGGER.warn("YouTube video {} plays its original audio: no client gave its {} audio as a "
                    + "stream of its own ({}).", trackInfo.identifier, dub.label(), e.getMessage());
            playSoundOnly(executor);
            return;
        }
        if (runs.isStopped()) return;
        LOGGER.info("YouTube video {} plays its {} audio, from {}.", trackInfo.identifier,
                dub.label(), streams.client());
        Throwable failure;
        try {
            runs.play(executor, new Streamed(streams, dub, true));
            return;
        } catch (Exception | LinkageError e) {
            failure = e;
        }
        if (runs.isStopped()) return;
        runs.playOn(executor, failure, "in its original audio");
        playSoundOnly(executor);
    }

    // The codecs every reporting watcher shows, what each may be sent, and what every watcher plays smoothly.
    PictureRoom room(int height) {
        VideoSink sink = runs.videoSink();
        Set<VideoCodec> codecs = EnumSet.of(VideoCodec.H264, VideoCodec.VP9, VideoCodec.AV1);
        if (sink != null) codecs.retainAll(sink.watchersShow(PictureSize.sixteenByNineWidth(height), height));
        Set<VideoCodec> fixed = allowed;
        if (fixed != null) codecs.retainAll(fixed);
        if (codecs.isEmpty()) codecs.add(VideoCodec.H264);
        long bits = sink == null ? 0 : sink.bandwidthKbps() * 1000;
        long most = maxBits;
        if (most > 0) bits = bits > 0 ? Math.min(bits, most) : most;
        return new PictureRoom(codecs, bits,
                sink == null ? PictureRoom.Smooth.ANY : sink::watchersPlaySmoothly);
    }

    private void keep(PictureRoom room) {
        allowed = room.passable();
        if (room.maxBitsPerSecond() > 0) maxBits = room.maxBitsPerSecond();
        roomChanged = false;
    }

    // A watcher who can't show the codec sent moves the room to one they can, at once; a share of the bandwidth
    // below the version sent moves it to a smaller one once that has lasted the hold.
    private boolean roomNarrows() {
        YoutubeStreams.Streams streams = playing;
        VideoSink sink = runs.videoSink();
        if (streams == null || sink == null || !runs.runPassesThrough()) {
            bitsOver.reset();
            return false;
        }
        int height = streams.videoHeight();
        VideoCodec codec = streams.picture().codec();
        Set<VideoCodec> shown = sink.watchersShow(PictureSize.sixteenByNineWidth(height), height);
        if (codec != null && codec != VideoCodec.H264 && !shown.contains(codec)) {
            Set<VideoCodec> narrowed = EnumSet.copyOf(allowed == null || allowed.isEmpty()
                    ? EnumSet.allOf(VideoCodec.class) : allowed);
            narrowed.retainAll(shown);
            narrowed.remove(codec);
            if (narrowed.isEmpty()) narrowed.add(VideoCodec.H264);
            allowed = narrowed;
            roomChanged = true;
            LOGGER.info("YouTube video {} moves from {} to a picture every viewer can show, until the "
                    + "next video.", trackInfo.identifier, codec.label());
            return true;
        }
        long budget = sink.bandwidthKbps() * 1000;
        long rate = streams.picture().bitsPerSecond();
        if (!bitsOver.held(budget > 0 && rate > budget, System.nanoTime())) return false;
        maxBits = budget;
        roomChanged = true;
        LOGGER.info("YouTube video {} moves to a smaller version, so its viewers together stay within the "
                + "server's video bandwidth.", trackInfo.identifier);
        return true;
    }

    @Override
    public PictureRetake pictureRetake() {
        CopyRuns.Step step = runs.judgePace();
        if (step == CopyRuns.Step.SMALLER || step == CopyRuns.Step.LARGER || roomNarrows()) {
            return PictureRetake.SEEK;
        }
        return runs.ownPathRetake(step, true, () -> new Streamed(sourceManager.streaming().resolve(source,
                trackInfo.identifier, runs.formatHeight(), false, null, room(runs.formatHeight()), failedClients), null,
                false));
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        try (CurrentSource.Use<YoutubeAudioSourceManager> use = sourceManager.current().use()) {
            source = use.source();
            processFrom(executor);
        }
    }

    private void processFrom(LocalAudioTrackExecutor executor) throws Exception {
        YoutubeVideoSourceManager.Streaming streaming = sourceManager.streaming();
        if (trackInfo.isStream) {
            play(executor, streaming, null);
            return;
        }
        List<YoutubeAudioTracks.Track> known = streaming.audioTracksKept(source, trackInfo.identifier);
        if (known == null && audio.wanted()) {
            known = streaming.audioTracks(source, trackInfo.identifier);
        }
        if (known != null) {
            play(executor, streaming, offer(known));
            return;
        }
        try (AutoCloseable watching = streaming.whenAudioTracksSeen(source, trackInfo.identifier, this::offer)) {
            play(executor, streaming, null);
        }
    }

    private void play(LocalAudioTrackExecutor executor, YoutubeVideoSourceManager.Streaming streaming,
                      YoutubeAudioTracks.Track dub) throws Exception {
        VideoSink sink = runs.videoSink();
        if (runs.isStopped()) return;
        if (sink == null || !sink.wantsPicture() || trackInfo.isStream) {
            playSoundOnly(executor, streaming, dub);
            return;
        }
        if (runs.isStopped()) return;
        if (!sink.hasScreens()) {
            runs.awaitScreen();
            if (dub != null) {
                playDub(executor, streaming, dub);
                return;
            }
            playOriginalSound(executor);
            return;
        }
        if (runs.pictureGivenUp()) {
            playSoundOnly(executor, streaming, dub);
            return;
        }
        YoutubeStreams.Streams streams;
        try {
            PictureRoom room = room(runs.formatHeight());
            streams = streaming.resolve(source, trackInfo.identifier, runs.formatHeight(),
                    runs.surroundWanted(), dub, room, failedClients);
            keep(room);
        } catch (IOException e) {
            if (runs.isStopped()) return;
            LOGGER.warn("YouTube video {} plays with sound only: no client gave its picture and its "
                    + "sound ({}).", trackInfo.identifier, e.getMessage());
            playSoundOnly(executor, streaming, dub);
            return;
        }
        if (runs.isStopped()) return;
        Streamed picture = new Streamed(streams, dub, false);
        if (!runs.takePlace(picture)) {
            LOGGER.info("YouTube video {} plays with sound only for now: this server has no room for "
                    + "another picture yet; its picture comes when there is.", trackInfo.identifier);
            runs.awaitPlace();
            runs.noPictureBecause(runs.refusalReason());
            playSoundOnly(executor, streaming, dub);
            return;
        }
        LOGGER.info("YouTube video {} plays its picture: {} lines from {}.",
                trackInfo.identifier, streams.videoHeight(), streams.client());
        startCaptions(streaming, streams);

        Throwable failure;
        try {
            runs.play(executor, picture);
            return;
        } catch (Exception | LinkageError e) {
            failure = e;
        }
        if (runs.isStopped()) return;
        runs.playOnWithoutPicture(executor, failure);
        runs.abandonPicture();
        // youtube-source's own path plays the original only, so a chosen track goes on as a sound-only copy.
        if (dub != null) {
            playDub(executor, streaming, dub);
            return;
        }
        playOriginalSound(executor);
    }

    private void startCaptions(YoutubeVideoSourceManager.Streaming streaming, YoutubeStreams.Streams streams) {
        VideoSink sink = runs.videoSink();
        if (sink == null) return;
        List<YoutubeCaptions.Track> tracks = streams.captions();
        if (tracks.isEmpty()) return;
        List<SubtitleChoice.Option> options = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            options.add(new SubtitleChoice.Option(captionKey(tracks.get(i)), tracks.get(i).name()));
        }
        sink.subtitleSource(new SubtitleSource() {
            @Override
            public List<SubtitleChoice.Option> options() {
                return options;
            }

            @Override
            public String autoKey(String playerLanguage) {
                return YoutubeCaptions.choose(tracks, playerLanguage).map(YoutubeVideoTrack::captionKey).orElse(null);
            }

            @Override
            public void extract(String key, CueSink deliver, BooleanSupplier wanted) {
                tracks.stream().filter(track -> captionKey(track).equals(key)).findFirst().ifPresent(track -> {
                    if (runs.isStopped() || !wanted.getAsBoolean()) return;
                    CueTrack cues = streaming.captions(source, track, trackInfo.identifier);
                    if (!cues.cues().isEmpty() && !runs.isStopped() && wanted.getAsBoolean()) {
                        deliver.accept(cues);
                    }
                });
            }
        });
    }

    private static String captionKey(YoutubeCaptions.Track track) {
        return "yt:" + track.languageCode() + (track.autoGenerated() ? ":asr" : "");
    }

    private void playSoundOnly(LocalAudioTrackExecutor executor, YoutubeVideoSourceManager.Streaming streaming,
                               YoutubeAudioTracks.Track dub) throws Exception {
        if (dub == null) {
            playSoundOnly(executor);
            return;
        }
        runs.abandonPicture();
        playDub(executor, streaming, dub);
    }

    private void playSoundOnly(LocalAudioTrackExecutor executor) throws Exception {
        runs.abandonPicture();
        playOriginalSound(executor);
    }

    // youtube-source's own path asks every client again, the failed one included, so once a client's streams failed
    // the sound comes from another client's, or the track fails as every client having refused it.
    private void playOriginalSound(LocalAudioTrackExecutor executor) throws Exception {
        if (failedClients.isEmpty()) {
            playOwnPath(executor);
            return;
        }
        YoutubeStreams.Streams streams;
        try {
            streams = sourceManager.streaming().resolveSound(source, trackInfo.identifier, runs.surroundWanted(),
                    null, failedClients);
        } catch (IOException e) {
            if (runs.isStopped()) return;
            throw everyClientRefused(e);
        }
        if (runs.isStopped()) return;
        LOGGER.info("YouTube video {} plays its sound from {}.", trackInfo.identifier, streams.client());
        try {
            runs.play(executor, new Streamed(streams, null, true));
        } catch (Exception e) {
            if (runs.isStopped() || !SourceFailure.in(e)) throw e;
            throw everyClientRefused(e);
        }
    }

    // Kept before it is thrown: LavaPlayer can end a track whose sound has run out before it reports why.
    private FriendlyException everyClientRefused(Exception cause) {
        FriendlyException failure = new FriendlyException("All clients failed to play this video.",
                FriendlyException.Severity.SUSPICIOUS, cause);
        endedBy = failure;
        return failure;
    }

    @Override
    public @Nullable FriendlyException endedBy() {
        return endedBy;
    }

    // youtube-source's own path through the source this run took, with the track's data, which may name an account.
    private void playOwnPath(LocalAudioTrackExecutor executor) throws Exception {
        YoutubeAudioTrack own = new YoutubeAudioTrack(trackInfo, source);
        own.setUserData(getUserData());
        processDelegate(own, executor);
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
        return new YoutubeVideoTrack(trackInfo, sourceManager);
    }

    private final class Streamed implements CopyRuns.Source {
        private final String name = "YouTube video " + trackInfo.identifier;
        private final YoutubeVideoSourceManager.Streaming streaming = sourceManager.streaming();
        private final YoutubeAudioTracks.Track dub;
        private final boolean soundOnly;
        private YoutubeStreams.Streams streams;
        private int soundAtResolution;
        private int resolutions = 1;

        Streamed(YoutubeStreams.Streams streams, YoutubeAudioTracks.Track dub, boolean soundOnly) {
            this.streams = streams;
            this.dub = dub;
            this.soundOnly = soundOnly;
        }

        @Override
        public boolean pictureOptional() {
            return soundOnly;
        }

        private YoutubeStreams.Streams resolveStreams(int formatHeight) throws IOException {
            if (soundOnly) {
                return streaming.resolveSound(source, trackInfo.identifier, runs.surroundWanted(), dub,
                        failedClients);
            }
            PictureRoom room = room(formatHeight);
            YoutubeStreams.Streams resolved = streaming.resolve(source, trackInfo.identifier, formatHeight,
                    runs.surroundWanted(), dub, room, failedClients);
            keep(room);
            return resolved;
        }

        @Override
        public CopyRun start(long startMillis, CopyRuns.Sizing sizing, boolean surround, boolean picture)
                throws IOException {
            if (!soundOnly) {
                resolveFor(sizing.formatHeight());
                playing = streams;
            }
            VideoCodec codec = soundOnly ? null : streams.picture().codec();
            boolean passes = picture && !soundOnly && runs.runPassesThrough() && codec != null;
            if (passes) runs.tellPassingThrough(PictureSize.sixteenByNineWidth(streams.videoHeight()),
                    streams.videoHeight());
            if (passes || !picture || soundOnly) {
                return moduleRelayed(passes ? streams : streams.withoutPicture(), passes);
            }
            PictureSize.Copy size = sizing.copy(PictureSize.sixteenByNineWidth(streams.videoHeight()),
                    streams.videoHeight());
            return runs.copying(this, moduleRelayed(streams, true), size);
        }

        private CopyRun moduleRelayed(YoutubeStreams.Streams resolved, boolean picture) throws IOException {
            YoutubeFiles files = YoutubeFiles.open(source::getInterface, resolved, name);
            try {
                return streaming.startModule(files, name, picture).owning(files);
            } catch (RuntimeException e) {
                files.close();
                throw e;
            }
        }

        // Resolved before the run is planned, so a room moved to another codec or version is planned as what it sends.
        @Override
        public void prepare() {
            if (!soundOnly) resolveFor(runs.formatHeight());
        }

        private void resolveFor(int formatHeight) {
            if ((formatHeight == streams.chosenFor() && !roomChanged) || resolutions >= MAX_RESOLUTIONS) return;
            resolutions++;
            try {
                streams = resolveStreams(formatHeight);
                soundAtResolution = runs.copiesWithSound();
            } catch (IOException e) {
                roomChanged = false;
                LOGGER.debug("YouTube video {} keeps its {}-line stream: {}", trackInfo.identifier,
                        streams.videoHeight(), e.getMessage());
            }
        }

        @Override
        public boolean hasSurroundTrack() {
            return streams.surround();
        }

        @Override
        public int pictureLines() {
            return soundOnly ? 0 : streams.videoHeight();
        }

        // Passed on by the media module, which decodes a 5.1 sound itself too.
        @Override
        public Plan.Source planSource() {
            VideoCodec codec = soundOnly ? null : streams.picture().codec();
            return new Plan.Source(pictureLines(), codec, false, VideoStream.Transfer.SDR);
        }

        @Override
        public boolean hasVideo() {
            return !soundOnly;
        }

        @Override
        public Passthrough.Decision passthrough() {
            VideoSink sink = runs.videoSink();
            if (soundOnly || sink == null) return null;
            YoutubeStreams.PictureFormat format = streams.picture();
            VideoCodec codec = format.codec();
            if (codec == null) {
                return Passthrough.Decision.copy("its picture is " + (format.codecs().isEmpty() ? "of an unknown kind"
                        : format.codecs()) + ", which is not passed through yet");
            }
            int height = streams.videoHeight();
            MediaProbe probe = new MediaProbe(trackInfo.length, true, true, height, format.frameRate(), List.of(),
                    VideoColour.UNSTATED, List.of(), PictureSize.sixteenByNineWidth(height), null,
                    new MediaProbe.VideoFormat(codec.ffmpegName(), "yuv420p", format.bitsPerSecond(), -1));
            return sink.passthrough(probe, true);
        }

        @Override
        public CopyRuns.Next ended(CopyRuns.RunEnd end) throws IOException {
            if (end.producedSound()) {
                if (!CopyRuns.stopsShort(trackInfo.length, end.soundEndMillis())) return CopyRuns.Next.END;
                resolveAgain("its sound stopped at " + end.soundEndMillis() + " ms of " + trackInfo.length);
                return CopyRuns.Next.CONTINUE;
            }
            if (!CopyRuns.stopsShort(trackInfo.length, end.startMillis())) return CopyRuns.Next.END;
            String why = "a copy from " + end.startMillis() + " ms played nothing";
            if (runs.copiesWithSound() == soundAtResolution) {
                throw new IOException(why + ", from streams that had not played");
            }
            resolveAgain(why);
            return CopyRuns.Next.AGAIN;
        }

        // Streams YouTube refuses part-way are that client's: the next client's take over from where the sound got.
        // A run that failed any other way, or was stopped meanwhile, ends as before.
        @Override
        public CopyRuns.Next failed(CopyRuns.RunEnd end, Exception failure) throws Exception {
            if (runs.isStopped() || !SourceFailure.in(failure)) throw failure;
            String client = streams.client();
            failedClients.add(client);
            boolean spent = resolutions >= MAX_RESOLUTIONS;
            try {
                resolveAgain("its streams from " + client + " failed at " + end.soundEndMillis() + " ms ("
                        + CopyRuns.reasons(failure) + ")");
            } catch (IOException e) {
                LOGGER.info("YouTube video {}: its streams from {} failed and {} ({}).", trackInfo.identifier, client,
                        spent ? "are not resolved again" : "no other client gave them", e.getMessage());
                throw failure;
            }
            return end.producedSound() ? CopyRuns.Next.CONTINUE : CopyRuns.Next.AGAIN;
        }

        private void resolveAgain(String why) throws IOException {
            if (resolutions >= MAX_RESOLUTIONS) {
                throw new IOException(why + ", and its streams were already resolved " + resolutions + " times");
            }
            resolutions++;
            streams = resolveStreams(runs.formatHeight());
            soundAtResolution = runs.copiesWithSound();
            LOGGER.info("YouTube video {}: {}; its streams were resolved again, from {}.",
                    trackInfo.identifier, why, streams.client());
        }
    }
}
