package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.CurrentSource;
import com.nachtraben.soundstage.core.video.CueTrack;
import com.nachtraben.soundstage.core.video.ModuleFeed;
import com.nachtraben.soundstage.core.video.YoutubeAudioTracks;
import com.nachtraben.soundstage.core.video.YoutubeCaptions;
import com.nachtraben.soundstage.core.video.YoutubeFiles;
import com.nachtraben.soundstage.core.video.YoutubeStreams;
import com.nachtraben.soundstage.core.video.PictureRoom;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.YoutubeSourceOptions;
import dev.lavalink.youtube.clients.skeleton.Client;
import dev.lavalink.youtube.track.YoutubeAudioTrack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInput;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class YoutubeVideoSourceManager extends YoutubeAudioSourceManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    interface Streaming {

        // Chosen within the room's codecs and bandwidth (null keeps the plain choice), in the track's language, from a
        // client whose streams have not failed this video.
        YoutubeStreams.Streams resolve(YoutubeAudioSourceManager source, String videoId, int targetHeight,
                                       boolean surround, YoutubeAudioTracks.Track track, PictureRoom room,
                                       Set<String> failedClients) throws IOException;

        default List<YoutubeAudioTracks.Track> audioTracks(YoutubeAudioSourceManager source, String videoId) {
            return List.of();
        }

        default List<YoutubeAudioTracks.Track> audioTracksKept(
                YoutubeAudioSourceManager source, String videoId) {
            return null;
        }

        default AutoCloseable whenAudioTracksSeen(YoutubeAudioSourceManager source, String videoId,
                Consumer<List<YoutubeAudioTracks.Track>> seen) {
            return () -> {
            };
        }

        default YoutubeStreams.Streams resolveSound(YoutubeAudioSourceManager source, String videoId,
                                                    boolean surround, YoutubeAudioTracks.Track track,
                                                    Set<String> failedClients) throws IOException {
            throw new IOException("this source of streams has no sound-only copies");
        }

        // The picture as it is and the sound, or the sound alone, read here by the media module.
        default CopyRun startModule(YoutubeFiles files, String name, boolean picture) {
            return new ModuleRun((startMillis, stopped) -> ModuleFeed.open(
                    picture ? files.video().source() : null, files.audio().source(), startMillis, stopped), name);
        }

        default CueTrack captions(YoutubeAudioSourceManager source, YoutubeCaptions.Track track, String videoId) {
            return CueTrack.EMPTY;
        }
    }

    private static final Streaming REAL = new Streaming() {

        @Override
        public List<YoutubeAudioTracks.Track> audioTracks(YoutubeAudioSourceManager source, String videoId) {
            return YoutubeStreams.audioTracks(source, videoId);
        }

        @Override
        public List<YoutubeAudioTracks.Track> audioTracksKept(
                YoutubeAudioSourceManager source, String videoId) {
            return YoutubeStreams.audioTracksKept(source, videoId);
        }

        @Override
        public AutoCloseable whenAudioTracksSeen(YoutubeAudioSourceManager source, String videoId,
                Consumer<List<YoutubeAudioTracks.Track>> seen) {
            return YoutubeStreams.whenAudioTracksSeen(source, videoId, seen);
        }

        @Override
        public YoutubeStreams.Streams resolveSound(YoutubeAudioSourceManager source, String videoId,
                                                   boolean surround, YoutubeAudioTracks.Track track,
                                                   Set<String> failedClients) throws IOException {
            return YoutubeStreams.resolveSound(source, videoId, surround, track, failedClients);
        }

        @Override
        public YoutubeStreams.Streams resolve(YoutubeAudioSourceManager source, String videoId, int targetHeight,
                                              boolean surround, YoutubeAudioTracks.Track track, PictureRoom room,
                                              Set<String> failedClients) throws IOException {
            return YoutubeStreams.resolve(source, videoId, targetHeight, surround, track, room, failedClients);
        }

        @Override
        public CueTrack captions(YoutubeAudioSourceManager source, YoutubeCaptions.Track track, String videoId) {
            try {
                CueTrack cues = YoutubeCaptions.fetch(source, track, reason -> LOGGER.info(
                        "YouTube video {} has captions this mod skips: {}. Later ones are counted, not "
                                + "logged.", videoId, reason));
                LOGGER.info("YouTube video {} shows captions \"{}\" ({}): {} cues.", videoId, track.name(),
                        track.languageCode(), cues.cues().size());
                return cues;
            } catch (IOException | RuntimeException e) {
                LOGGER.info("YouTube video {} shows no captions: \"{}\" could not be fetched ({}).",
                        videoId, track.name(), e.getMessage());
                return CueTrack.EMPTY;
            }
        }
    };

    private final Streaming streaming;
    private final CurrentSource<YoutubeAudioSourceManager> current;

    public YoutubeVideoSourceManager(YoutubeSourceOptions options, Client[] clients,
                                     CurrentSource<YoutubeAudioSourceManager> current) {
        this(options, clients, REAL, current);
    }

    YoutubeVideoSourceManager(YoutubeSourceOptions options, Client[] clients, Streaming streaming,
                              CurrentSource<YoutubeAudioSourceManager> current) {
        super(options, clients);
        this.streaming = streaming;
        this.current = current;
    }

    Streaming streaming() {
        return streaming;
    }

    // Where a track takes its source as it starts: the server's source in place, which may be newer than this one.
    CurrentSource<YoutubeAudioSourceManager> current() {
        return current;
    }

    @Override
    public YoutubeAudioTrack buildAudioTrack(AudioTrackInfo trackInfo) {
        return new YoutubeVideoTrack(trackInfo, this);
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) {
        return new YoutubeVideoTrack(trackInfo, this);
    }
}
