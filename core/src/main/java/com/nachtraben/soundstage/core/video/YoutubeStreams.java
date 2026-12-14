package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.LogText;
import com.nachtraben.soundstage.core.YoutubeSignIn;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import dev.lavalink.youtube.CannotBeLoaded;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.clients.skeleton.Client;
import dev.lavalink.youtube.http.OauthClient;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import dev.lavalink.youtube.track.format.StreamFormat;
import dev.lavalink.youtube.track.format.TrackFormats;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

        Streams withCaptions(List<YoutubeCaptions.Track> found) {
            return new Streams(video, videoContainer, audio, audioContainer, videoHeight, chosenFor, client,
                    audioChannels, found, picture, fits);
        }
    }

    private YoutubeStreams() {}

    public static List<YoutubeAudioTracks.Track> audioTracks(YoutubeAudioSourceManager source, String videoId) {
        List<YoutubeAudioTracks.Track> kept = audioTracksKept(source, videoId);
        if (kept != null) return kept;
        try (HttpInterface http = source.getInterface()) {
            for (Client client : source.getClients()) {
                if (!(client instanceof YoutubeAudioTracks.Source) || !client.supportsFormatLoading()) continue;
                signIn(http, client);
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

    // `failedClients` names the clients whose streams already failed this video; they are not asked again, but for a
    // dub, which only one client carries.
    public static Streams resolveSound(YoutubeAudioSourceManager source, String videoId, boolean surround,
                                       YoutubeAudioTracks.Track track, Set<String> failedClients) throws IOException {
        return firstClient(source, videoId, 0, passedOver(track, failedClients), formats -> {
            Optional<StreamFormat> sound = YoutubeVideoFormats.chooseSound(formats.getFormats(), surround, track);
            return sound.isEmpty()
                    ? Pick.refused("no sound-only stream" + (track == null ? "" : " in " + track.label()))
                    : new Pick(new YoutubeVideoFormats.Choice(null, 0, sound.get(), true), null);
        });
    }

    // `room` names the codecs the watchers can be sent as they are and their bandwidth; null keeps the plain choice.
    public static Streams resolve(YoutubeAudioSourceManager source, String videoId, int targetHeight,
                                  boolean surround, YoutubeAudioTracks.Track track, PictureRoom room,
                                  Set<String> failedClients) throws IOException {
        return firstClient(source, videoId, targetHeight, passedOver(track, failedClients), formats -> {
            Optional<YoutubeVideoFormats.Choice> choice = room == null
                    ? YoutubeVideoFormats.choose(formats.getFormats(), targetHeight, surround, track)
                    : YoutubeVideoFormats.choose(formats.getFormats(), targetHeight, surround, track, room);
            if (choice.isEmpty()) {
                return Pick.refused("no picture-only and sound-only pair, nor a picture with its sound, among "
                        + formats.getFormats().size() + " formats");
            }
            return new Pick(choice.get(), null);
        });
    }

    // A dub is carried by few clients, so it is asked of every one again, the one whose streams failed included.
    private static Set<String> passedOver(YoutubeAudioTracks.Track track, Set<String> failedClients) {
        return track != null && !track.original() ? Set.of() : failedClients;
    }

    // Whether the client's requests carry an account this source holds a live token for.
    public static boolean signedIn(YoutubeAudioSourceManager source, Client client) {
        if (!client.supportsOAuth() || client.getOauthClient() == null) return false;
        YoutubeOauth2Handler handler = YoutubeSignIn.handler(source, client.getOauthClient());
        return handler != null && handler.hasAccessToken();
    }

    // Signed out, Android VR's streams are refused about 20 MB in: its pair comes after every picture with its sound.
    private static boolean late(YoutubeAudioSourceManager source, Client client) {
        return client.getOauthClient() == OauthClient.VR && !signedIn(source, client);
    }

    // Tells the source's HTTP filter whether the client signs in, and with which account kind (TV or VR).
    static void signIn(HttpInterface http, Client client) {
        http.getContext().setAttribute(Client.OAUTH_CLIENT_ATTRIBUTE, client.supportsOAuth());
        http.getContext().setAttribute(Client.OAUTH_CLIENT_TYPE_ATTRIBUTE, client.getOauthClient());
    }

    // The formats one client's answer gives, or why it gives none; a choice with no video is the sound alone.
    private record Pick(YoutubeVideoFormats.Choice choice, String refused) {
        static Pick refused(String why) {
            return new Pick(null, why);
        }
    }

    // Each client that has not failed this video, in turn, until one gives a pair on googlevideo.com; then a picture
    // with its own sound, then a signed-out Android VR pair. Else every client's reason, joined.
    private static Streams firstClient(YoutubeAudioSourceManager source, String videoId, int chosenFor,
                                       Set<String> failedClients, Function<TrackFormats, Pick> picker)
            throws IOException {
        List<String> failures = new ArrayList<>();
        Streams muxed = null;
        Streams late = null;
        try (HttpInterface http = source.getInterface()) {
            for (Client client : source.getClients()) {
                if (!client.supportsFormatLoading()) continue;
                String name = client.getIdentifier();
                if (failedClients.contains(name)) {
                    failures.add(name + ": its streams already failed this video");
                    continue;
                }
                signIn(http, client);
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
                    boolean muxedPick = pick.choice().muxed();
                    boolean latePick = !muxedPick && pick.choice().video() != null && late(source, client);
                    if (muxedPick ? muxed != null : latePick && late != null) continue;
                    Streams streams = streams(source, http, client, formats, pick.choice(), chosenFor);
                    if (muxedPick) {
                        muxed = streams;
                    } else if (latePick) {
                        late = streams;
                    } else {
                        return captioned(source, videoId, streams);
                    }
                } catch (Refused e) {
                    failures.add(name + ": " + e.getMessage());
                } catch (CannotBeLoaded e) {
                    failures.add(name + ": " + describe(e.getCause() != null ? e.getCause() : e));
                } catch (Exception e) {
                    failures.add(name + ": " + describe(e));
                }
            }
        }
        if (muxed != null || late != null) return captioned(source, videoId, muxed != null ? muxed : late);
        throw new IOException(failures.isEmpty() ? "no client of this YouTube source loads formats"
                : String.join("; ", failures));
    }

    private static final class Refused extends Exception {
        Refused(String why) {
            super(why, null, false, false);
        }
    }

    // The captions are the ones kept once the client is chosen, so a later client's answer is not missed.
    private static Streams captioned(YoutubeAudioSourceManager source, String videoId, Streams streams) {
        return streams.video() == null ? streams : streams.withCaptions(captionsKept(source, videoId));
    }

    private static Streams streams(YoutubeAudioSourceManager source, HttpInterface http, Client client,
                                   TrackFormats formats, YoutubeVideoFormats.Choice pick, int chosenFor)
            throws Exception {
        StreamFormat video = pick.video();
        Optional<StreamContainer> videoContainer = video == null ? Optional.empty() : containerOf(video);
        Optional<StreamContainer> audioContainer = containerOf(pick.audio());
        if (video != null && videoContainer.isEmpty() || audioContainer.isEmpty()) {
            throw new Refused("a stream in a container other than MP4 or WebM");
        }
        URI videoUrl = video == null ? null : playbackUrl(source, http, client, formats, video);
        URI audioUrl = pick.muxed() ? videoUrl : playbackUrl(source, http, client, formats, pick.audio());
        if (video != null && !YoutubeStreamUrls.isAcceptable(videoUrl) || !YoutubeStreamUrls.isAcceptable(audioUrl)) {
            throw new Refused("a stream not on https://*.googlevideo.com");
        }
        String name = client.getIdentifier();
        int channels = (int) pick.audio().getAudioChannels();
        if (video == null) {
            return new Streams(null, null, audioUrl, audioContainer.get(), 0, chosenFor, name, channels,
                    List.of(), PictureFormat.UNKNOWN, true);
        }
        return new Streams(videoUrl, videoContainer.get(), audioUrl, audioContainer.get(), pick.videoHeight(),
                chosenFor, name, channels, List.of(), YoutubeVideoFormats.pictureFormat(video), pick.fits());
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
