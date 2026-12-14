package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.LogText;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import dev.lavalink.youtube.CannotBeLoaded;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.clients.skeleton.Client;
import dev.lavalink.youtube.track.format.StreamFormat;
import dev.lavalink.youtube.track.format.TrackFormats;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

public final class YoutubeStreams {

    public record PictureFormat(String codecs, long bitsPerSecond, double frameRate) {
        public static final PictureFormat UNKNOWN = new PictureFormat("", 0, 0);

        public VideoCodec codec() {
            return VideoCodec.ofCodecs(codecs);
        }
    }

    // `fits` is false when the picture chosen is more than each viewer may be sent, so it is to be converted.
    public record Streams(URI video, StreamContainer videoContainer, URI audio, StreamContainer audioContainer,
                          int videoHeight, int chosenFor, String client, int audioChannels,
                          List<YoutubeCaptions.Track> captions, PictureFormat picture, boolean fits) {
        public Streams {
            captions = List.copyOf(captions);
            picture = picture == null ? PictureFormat.UNKNOWN : picture;
        }

        public boolean surround() {
            return audioChannels >= 6;
        }

        // The sound alone, for a run that sends no picture.
        public Streams withoutPicture() {
            return new Streams(null, null, audio, audioContainer, 0, chosenFor, client, audioChannels, captions,
                    picture, fits);
        }
    }

    private YoutubeStreams() {}

    public static List<YoutubeAudioTracks.Track> audioTracks(YoutubeAudioSourceManager source, String videoId) {
        List<YoutubeAudioTracks.Track> kept = audioTracksKept(source, videoId);
        if (kept != null) return kept;
        try (HttpInterface http = source.getInterface()) {
            for (Client client : source.getClients()) {
                if (!(client instanceof YoutubeAudioTracks.Source) || !client.supportsFormatLoading()) continue;
                http.getContext().setAttribute(Client.OAUTH_CLIENT_ATTRIBUTE, client.supportsOAuth());
                try {
                    client.loadFormats(source, http, videoId);
                } catch (CannotBeLoaded | Exception | LinkageError ignored) {
                }
                List<YoutubeAudioTracks.Track> asked = audioTracksKept(source, videoId);
                return asked == null ? List.of() : asked;
            }
        } catch (IOException e) {
            return List.of();
        }
        return List.of();
    }

    public static AutoCloseable whenAudioTracksSeen(YoutubeAudioSourceManager source, String videoId,
                                                    Consumer<List<YoutubeAudioTracks.Track>> seen) {
        List<AutoCloseable> watching = new ArrayList<>();
        for (Client client : source.getClients()) {
            if (client instanceof YoutubeAudioTracks.Source kept) watching.add(kept.whenSeen(videoId, seen));
        }
        return () -> {
            for (AutoCloseable watch : watching) watch.close();
        };
    }

    public static List<YoutubeAudioTracks.Track> audioTracksKept(YoutubeAudioSourceManager source, String videoId) {
        for (Client client : source.getClients()) {
            if (client instanceof YoutubeAudioTracks.Source kept) {
                List<YoutubeAudioTracks.Track> tracks = kept.audioTracksOf(videoId);
                if (tracks != null) return tracks;
            }
        }
        return null;
    }

    public static Streams resolveSound(YoutubeAudioSourceManager source, String videoId, boolean surround,
                                       YoutubeAudioTracks.Track track) throws IOException {
        return firstClient(source, videoId, 0, formats -> {
            Optional<StreamFormat> sound = YoutubeVideoFormats.chooseSound(formats.getFormats(), surround, track);
            return sound.isEmpty()
                    ? Pick.refused("no sound-only stream" + (track == null ? "" : " in " + track.label()))
                    : new Pick(null, 0, sound.get(), true, null);
        });
    }

    // `room` names the codecs the watchers can be sent as they are and their bandwidth; null keeps the plain choice.
    public static Streams resolve(YoutubeAudioSourceManager source, String videoId, int targetHeight,
                                  boolean surround, YoutubeAudioTracks.Track track, PictureRoom room)
            throws IOException {
        return firstClient(source, videoId, targetHeight, formats -> {
            Optional<YoutubeVideoFormats.Choice> choice = room == null
                    ? YoutubeVideoFormats.choose(formats.getFormats(), targetHeight, surround, track)
                    : YoutubeVideoFormats.choose(formats.getFormats(), targetHeight, surround, track, room);
            if (choice.isEmpty()) {
                return Pick.refused("no picture-only and sound-only pair among " + formats.getFormats().size()
                        + " formats");
            }
            YoutubeVideoFormats.Choice chosen = choice.get();
            return new Pick(chosen.video(), chosen.videoHeight(), chosen.audio(), chosen.fits(), null);
        });
    }

    // The formats one client's answer gives, or why it gives none; a null video is the sound alone.
    private record Pick(StreamFormat video, int videoHeight, StreamFormat audio, boolean fits, String refused) {
        static Pick refused(String why) {
            return new Pick(null, 0, null, false, why);
        }
    }

    // Each client in turn until one's formats give streams on googlevideo.com; else every client's reason, joined.
    private static Streams firstClient(YoutubeAudioSourceManager source, String videoId, int chosenFor,
                                       Function<TrackFormats, Pick> picker) throws IOException {
        List<String> failures = new ArrayList<>();
        try (HttpInterface http = source.getInterface()) {
            for (Client client : source.getClients()) {
                if (!client.supportsFormatLoading()) continue;
                http.getContext().setAttribute(Client.OAUTH_CLIENT_ATTRIBUTE, client.supportsOAuth());
                String name = client.getIdentifier();
                try {
                    TrackFormats formats = client.loadFormats(source, http, videoId);
                    if (formats == null) {
                        failures.add(name + ": no formats");
                        continue;
                    }
                    Pick pick = picker.apply(formats);
                    if (pick.refused() != null) {
                        failures.add(name + ": " + pick.refused());
                        continue;
                    }
                    StreamFormat video = pick.video();
                    Optional<StreamContainer> videoContainer = video == null ? Optional.empty() : containerOf(video);
                    Optional<StreamContainer> audioContainer = containerOf(pick.audio());
                    if (video != null && videoContainer.isEmpty() || audioContainer.isEmpty()) {
                        failures.add(name + ": a stream in a container other than MP4 or WebM");
                        continue;
                    }
                    URI videoUrl = video == null ? null : playbackUrl(source, http, client, formats, video);
                    URI audioUrl = playbackUrl(source, http, client, formats, pick.audio());
                    if (video != null && !YoutubeStreamUrls.isAcceptable(videoUrl)
                            || !YoutubeStreamUrls.isAcceptable(audioUrl)) {
                        failures.add(name + ": a stream not on https://*.googlevideo.com");
                        continue;
                    }
                    int channels = (int) pick.audio().getAudioChannels();
                    if (video == null) {
                        return new Streams(null, null, audioUrl, audioContainer.get(), 0, chosenFor, name, channels,
                                List.of(), PictureFormat.UNKNOWN, true);
                    }
                    return new Streams(videoUrl, videoContainer.get(), audioUrl, audioContainer.get(),
                            pick.videoHeight(), chosenFor, name, channels, captionsKept(source, videoId),
                            YoutubeVideoFormats.pictureFormat(video), pick.fits());
                } catch (CannotBeLoaded e) {
                    failures.add(name + ": " + describe(e.getCause() != null ? e.getCause() : e));
                } catch (Exception e) {
                    failures.add(name + ": " + describe(e));
                }
            }
        }
        throw new IOException(failures.isEmpty() ? "no client of this YouTube source loads formats"
                : String.join("; ", failures));
    }

    private static List<YoutubeCaptions.Track> captionsKept(YoutubeAudioSourceManager source, String videoId) {
        for (Client client : source.getClients()) {
            if (client instanceof YoutubeCaptions.Source kept) {
                List<YoutubeCaptions.Track> tracks = kept.captionsOf(videoId);
                if (!tracks.isEmpty()) return tracks;
            }
        }
        return List.of();
    }

    private static URI playbackUrl(YoutubeAudioSourceManager source, HttpInterface http, Client client,
                                   TrackFormats formats, StreamFormat format) throws Exception {
        URI url = format.getUrl();
        if (client.requirePlayerScript()) {
            URI deciphered = source.getCipherManager().resolveFormatUrl(http, formats.getPlayerScriptUrl(), format);
            url = client.transformPlaybackUri(format.getUrl(), deciphered);
        }
        return url;
    }

    private static Optional<StreamContainer> containerOf(StreamFormat format) {
        return StreamContainer.ofMime(format.getType().getMimeType());
    }

    private static String describe(Throwable e) {
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null ? "" : " (" + LogText.withoutUrls(message) + ")");
    }
}
