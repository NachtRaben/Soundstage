package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.video.ScreenedTransport;
import com.sedmelluq.discord.lavaplayer.format.Pcm16AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.twitch.TwitchStreamAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.vimeo.VimeoAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpConfigurable;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.YoutubeSourceOptions;
import dev.lavalink.youtube.clients.IosWithThumbnail;
import dev.lavalink.youtube.clients.Tv;
import dev.lavalink.youtube.clients.Web;
import dev.lavalink.youtube.clients.skeleton.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Modifier;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class AudioSourceRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final String CLIENT_PACKAGE = Tv.class.getPackageName() + ".";
    private static final String CONFIG_CLIENT_PACKAGE =
            String.join(".", "dev", "lavalink", "youtube", "clients") + ".";

    private AudioSourceRegistry() {}

    // What the YouTube source is made from: a change to any of it makes a new source when a server starts.
    record YoutubeBuild(List<String> clients, YoutubeCipherService cipher) {
        static YoutubeBuild of(AudioSourceSettings settings) {
            return new YoutubeBuild(requestedClients(settings), YoutubeCipherService.of(settings));
        }
    }

    public static final class Result {
        private final AudioPlayerManager playerManager;
        private final GatedSourceManager<YoutubeAudioSourceManager> youtubeGate;
        private volatile YoutubeBuild youtubeBuild;

        Result(AudioPlayerManager playerManager, GatedSourceManager<YoutubeAudioSourceManager> youtubeGate,
               YoutubeBuild youtubeBuild) {
            this.playerManager = playerManager;
            this.youtubeGate = youtubeGate;
            this.youtubeBuild = youtubeBuild;
        }

        public AudioPlayerManager playerManager() {
            return playerManager;
        }

        public YoutubeAudioSourceManager youtubeSource() {
            return youtubeGate.delegate();
        }
    }

    public static void refreshYoutube(Result result, AudioSourceSettings settings, YoutubeSourceFactory factory) {
        YoutubeBuild wanted = YoutubeBuild.of(settings);
        if (wanted.equals(result.youtubeBuild)) return;
        YoutubeAudioSourceManager old = result.youtubeGate.delegate();
        result.youtubeGate.replace(buildYoutube(settings, wanted, factory));
        result.youtubeBuild = wanted;
        old.shutdown();
    }

    // Search is allowed at each load, so turning it off applies at once without rebuilding the source.
    public static boolean youtubeOpens(AudioSourceSettings settings, String address) {
        return settings.enableYoutube() && (settings.allowYoutubeSearch() || !SourceKey.isYoutubeSearch(address));
    }

    // A featured station's own stream plays with web links off: it is built in, and no player chose its address.
    public static boolean webLinkOpens(AudioSourceSettings settings, String address) {
        return settings.enableHttp() || address != null && FeaturedStations.playing(address, address) != null;
    }

    // The allow and deny lists hold for every address a link leads to: a web source checks a redirect or playlist
    // entry met as a track loads before any source takes it, and one met while it plays answers to hopAllowed.
    static boolean webLink(AudioSourceSettings settings, String address) {
        if (!webLinkOpens(settings, address)) return false;
        if (address != null && !settings.urlAllowed(address)) {
            throw new FriendlyException(LoadFailureMessage.REFUSED_LINK, FriendlyException.Severity.COMMON, null);
        }
        return true;
    }

    static boolean hopAllowed(AudioSourceSettings settings, URI hop) {
        String address = hop.toString();
        return webLinkOpens(settings, address) && settings.urlAllowed(address);
    }

    public static <T extends AudioSourceManager> AudioSourceManager gated(T source, BooleanSupplier enabled) {
        return new GatedSourceManager<>(source, enabled);
    }

    private static List<String> requestedClients(AudioSourceSettings settings) {
        List<String> requested = settings.youtubeClients();
        return requested == null || requested.isEmpty()
                ? AudioSourceSettings.DEFAULT_YOUTUBE_CLIENTS : List.copyOf(requested);
    }

    @FunctionalInterface
    public interface YoutubeSourceFactory {
        YoutubeAudioSourceManager create(YoutubeSourceOptions options, Client[] clients);
    }

    @FunctionalInterface
    public interface HttpSourceFactory {
        ScreenedHttpSource create(boolean admitted, ScreenedTransport.Reach reach, AudioSourceSettings players);
    }

    public static Result create(AudioSourceSettings settings, List<? extends AudioSourceManager> first,
                                YoutubeSourceFactory youtubeFactory,
                                Supplier<? extends TwitchStreamAudioSourceManager> twitchFactory,
                                HttpSourceFactory httpFactory) {
        AudioPlayerManager manager = new SeekToEndPlayerManager(settings::resamplingQuality);
        for (AudioSourceManager source : first) {
            manager.registerSourceManager(source);
        }

        manager.getConfiguration().setOutputFormat(
                new Pcm16AudioDataFormat(
                        2,
                        48000,
                        AudibleClock.FRAME_SAMPLES,
                        true
                )
        );

        YoutubeBuild youtubeBuild = YoutubeBuild.of(settings);
        GatedSourceManager<YoutubeAudioSourceManager> youtube = new GatedSourceManager<>(
                buildYoutube(settings, youtubeBuild, youtubeFactory), address -> youtubeOpens(settings, address));
        manager.registerSourceManager(youtube);

        manager.registerSourceManager(gated(publicOnly(SoundCloudSource.create()), settings::enableSoundCloud));
        manager.registerSourceManager(gated(publicOnly(new BandcampHostSource()), settings::enableBandcamp));
        manager.registerSourceManager(gated(publicOnly(new VimeoAudioSourceManager()), settings::enableVimeo));
        manager.registerSourceManager(gated(publicOnly(twitchFactory.get()), settings::enableTwitch));

        manager.registerSourceManager(new GatedSourceManager<>(httpFactory.create(true,
                ScreenedTransport.Reach.admitted(settings::allowPrivateNetworkHosts), settings),
                address -> webLink(settings, address)));
        manager.registerSourceManager(new GatedSourceManager<>(
                httpFactory.create(false, ScreenedTransport.Reach.publicOnly(), settings),
                address -> webLink(settings, address)));

        return new Result(manager, youtube, youtubeBuild);
    }

    private static YoutubeAudioSourceManager buildYoutube(AudioSourceSettings settings, YoutubeBuild build,
                                                          YoutubeSourceFactory factory) {
        String refreshToken = Objects.requireNonNullElse(settings.oauthRefreshToken(), "");

        List<Client> clients = resolveClients(build.clients());

        boolean listed = false;
        for (Client client : clients) listed |= client instanceof Tv;
        if (!listed) {
            clients.add(new SignedInTv(() -> !Objects.requireNonNullElse(settings.oauthRefreshToken(), "").isEmpty()));
        }

        // Search is allowed here and asked at each load (youtubeOpens).
        YoutubeSourceOptions options = new YoutubeSourceOptions().setAllowSearch(true);
        YoutubeCipherService cipher = build.cipher();
        if (cipher != null) {
            options.setRemoteCipher(cipher.address(), cipher.password(), YoutubeCipherService.USER_AGENT);
            LOGGER.info("YouTube's player script is read by the cipher service at {}.", cipher.address());
        } else if (!YoutubeCipherService.isOff(settings.youtubeCipherAddress())) {
            LOGGER.warn("youtubeCipherAddress is not an http or https address of its own, so this server reads "
                    + "YouTube's player script itself.");
        }
        YoutubeAudioSourceManager youtube = factory.create(options, clients.toArray(new Client[0]));

        if (!refreshToken.isEmpty()) {
            youtube.useOauth2(refreshToken, true);
        }

        String poToken = Objects.requireNonNullElse(settings.poToken(), "");
        String visitorData = Objects.requireNonNullElse(settings.visitorData(), "");
        if (!poToken.isEmpty() && !visitorData.isEmpty()) {
            Web.setPoTokenAndVisitorData(poToken, visitorData);
        }

        String admitted = cipher == null ? null : cipher.host();
        youtube.getHttpInterfaceManager().configureBuilder(builder -> ScreenedConnections.install(builder,
                ScreenedDnsResolver.platform(youtube.getSourceName(), admitted)));
        return youtube;
    }

    static <T extends AudioSourceManager
            & HttpConfigurable> T publicOnly(T source) {
        source.configureBuilder(builder ->
                ScreenedConnections.install(builder, ScreenedDnsResolver.platform(source.getSourceName())));
        return source;
    }

    static List<Client> resolveClients(List<String> names) {
        List<Client> clients = new ArrayList<>();
        for (String name : names) {
            String simple = name.startsWith(CONFIG_CLIENT_PACKAGE)
                    ? name.substring(CONFIG_CLIENT_PACKAGE.length()) : name;
            if (!isSimpleName(simple)) {
                LOGGER.warn("'{}' is not the name of a youtube-source client — skipping.", name);
                continue;
            }
            try {
                Class<?> type = Class.forName(CLIENT_PACKAGE + simple, false, Tv.class.getClassLoader());
                if (!Client.class.isAssignableFrom(type)) {
                    LOGGER.warn("'{}' is not a youtube-source client — skipping.", name);
                    continue;
                }
                Object instance = type == IosWithThumbnail.class
                        ? new CompatibleIosWithThumbnail() : type.getDeclaredConstructor().newInstance();
                clients.add((Client) instance);
            } catch (ReflectiveOperationException | LinkageError e) {
                LOGGER.warn("YouTube client '{}' is not available in this youtube-source "
                        + "({}) — skipping.", name, e.toString());
            }
        }
        return clients;
    }

    public static boolean isClientName(String name) {
        if (name == null) return false;
        String simple = name.startsWith(CONFIG_CLIENT_PACKAGE) ? name.substring(CONFIG_CLIENT_PACKAGE.length()) : name;
        if (!isSimpleName(simple)) return false;
        try {
            Class<?> type = Class.forName(CLIENT_PACKAGE + simple, false, Tv.class.getClassLoader());
            return Client.class.isAssignableFrom(type) && !Modifier.isAbstract(type.getModifiers());
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private static boolean isSimpleName(String name) {
        if (name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0))) return false;
        for (int i = 1; i < name.length(); i++) {
            if (!Character.isJavaIdentifierPart(name.charAt(i))) return false;
        }
        return true;
    }
}
