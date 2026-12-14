package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.nachtraben.soundstage.core.hive365.FeaturedStations;
import com.nachtraben.soundstage.core.lifetime.LifetimeExecutor;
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
import dev.lavalink.youtube.http.OauthClient;
import dev.lavalink.youtube.http.YoutubeOauth2Handler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Modifier;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class AudioSourceRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final String CLIENT_PACKAGE = Tv.class.getPackageName() + ".";
    private static final String CONFIG_CLIENT_PACKAGE =
            String.join(".", "dev", "lavalink", "youtube", "clients") + ".";

    private AudioSourceRegistry() {}

    // What the YouTube source is made from: a change to any of it makes a new source when a server starts, when the
    // settings file is reloaded or when an operator changes a setting.
    record YoutubeBuild(List<String> clients, YoutubeCipherService cipher) {
        static YoutubeBuild of(AudioSourceSettings settings) {
            return new YoutubeBuild(requestedClients(settings), YoutubeCipherService.of(settings));
        }
    }

    public static final class Result {
        private final AudioPlayerManager playerManager;
        private final CurrentSource<YoutubeAudioSourceManager> youtube;
        // Builds and sign-ins one at a time, so a sign-in asked after a rebuild reaches the source it put in place.
        private final ScheduledExecutorService youtubeWork = LifetimeExecutor.scheduled("Soundstage-YouTube-Source");
        private volatile YoutubeBuild youtubeWanted;
        private YoutubeBuild youtubeBuilt;

        Result(AudioPlayerManager playerManager, CurrentSource<YoutubeAudioSourceManager> youtube,
               YoutubeBuild youtubeBuild) {
            this.playerManager = playerManager;
            this.youtube = youtube;
            this.youtubeWanted = youtubeBuild;
            this.youtubeBuilt = youtubeBuild;
        }

        public AudioPlayerManager playerManager() {
            return playerManager;
        }

        public YoutubeAudioSourceManager youtubeSource() {
            return youtube.get();
        }

        private void rebuild(AudioSourceSettings settings, YoutubeSourceFactory factory) {
            YoutubeBuild wanted = youtubeWanted;
            if (wanted.equals(youtubeBuilt) || youtube.closed()) return;
            YoutubeAudioSourceManager made;
            try {
                made = buildYoutube(settings, wanted, factory, youtube);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("The YouTube source could not be made again; the one in place stays ({})", e.toString());
                return;
            }
            if (!signIns(made, settings)) {
                made.shutdown();
                return;
            }
            // A change made meanwhile asked for another source, which the task it queued builds.
            if (!wanted.equals(youtubeWanted)) {
                made.shutdown();
                return;
            }
            youtube.replace(made);
            youtubeBuilt = wanted;
        }

        // False when signing in threw, which is logged; a rebuild then keeps the source in place.
        private boolean signIns(YoutubeAudioSourceManager source, AudioSourceSettings settings) {
            try {
                for (OauthClient account : YoutubeSignIn.ACCOUNTS) {
                    String token = YoutubeSignIn.token(settings, account);
                    if (!token.isEmpty()) signIn(source, account, token, settings).attempt();
                }
                return true;
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("The YouTube source could not be signed in ({})", e.toString());
                return false;
            }
        }

        private YoutubeSignIn signIn(YoutubeAudioSourceManager source, OauthClient account, String token,
                                     AudioSourceSettings settings) {
            return new YoutubeSignIn(source, account, token, () -> youtube.get() == source && !youtube.closed()
                    && token.equals(YoutubeSignIn.token(settings, account)), youtubeWork);
        }
    }

    // Built on the YouTube source's own thread, as signing in asks Google and can take seconds: videos started
    // meanwhile use the source in place. Of changes made in quick succession the last wins.
    public static CompletableFuture<Void> refreshYoutube(Result result, AudioSourceSettings settings,
                                                         YoutubeSourceFactory factory) {
        result.youtubeWanted = YoutubeBuild.of(settings);
        return CompletableFuture.runAsync(() -> result.rebuild(settings, factory), result.youtubeWork);
    }

    // Signs the source in place in to an account just signed in on Server settings, on the source's own thread. The
    // token must already be saved: a later rebuild reads it from the settings.
    public static CompletableFuture<YoutubeSignIn.Outcome> signIn(Result result, AudioSourceSettings settings,
                                                                  OauthClient account, String token) {
        return CompletableFuture.supplyAsync(() -> {
            YoutubeSignIn signIn = result.signIn(result.youtube.get(), account, token, settings);
            return signIn.done() ? YoutubeSignIn.Outcome.IN : signIn.attempt();
        }, result.youtubeWork);
    }

    // Clears an account from the source in place after any rebuild or sign-in queued before, so none signs it back in.
    // The token must already be cleared from the settings, which a later rebuild reads.
    public static CompletableFuture<Void> signOut(Result result, OauthClient account) {
        return CompletableFuture.runAsync(() -> {
            YoutubeAudioSourceManager source = result.youtube.get();
            YoutubeOauth2Handler handler = source == null ? null : YoutubeSignIn.handler(source, account);
            if (handler != null) handler.setRefreshToken("", true);
        }, result.youtubeWork);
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

    // Given the holder of the source in place, which a track takes its source from as it starts.
    @FunctionalInterface
    public interface YoutubeSourceFactory {
        YoutubeAudioSourceManager create(YoutubeSourceOptions options, Client[] clients,
                                         CurrentSource<YoutubeAudioSourceManager> current);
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

        // Made here, signed in on its own thread: until Google answers, videos play from the clients that need no
        // account.
        YoutubeBuild youtubeBuild = YoutubeBuild.of(settings);
        CurrentSource<YoutubeAudioSourceManager> youtube = new CurrentSource<>();
        YoutubeAudioSourceManager made = buildYoutube(settings, youtubeBuild, youtubeFactory, youtube);
        youtube.replace(made);
        manager.registerSourceManager(new GatedSourceManager<>(youtube, address -> youtubeOpens(settings, address)));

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

        Result result = new Result(manager, youtube, youtubeBuild);
        result.youtubeWork.execute(() -> result.signIns(made, settings));
        return result;
    }

    // Asks nothing of the network; signing in is apart (Result.signIns).
    private static YoutubeAudioSourceManager buildYoutube(AudioSourceSettings settings, YoutubeBuild build,
                                                          YoutubeSourceFactory factory,
                                                          CurrentSource<YoutubeAudioSourceManager> current) {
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
        YoutubeAudioSourceManager youtube = factory.create(options, clients.toArray(new Client[0]), current);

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
