package com.nachtraben.soundstage.config;

import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.core.AudioSourceRegistry;
import com.nachtraben.soundstage.core.acoustics.ReachLimit;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration.ResamplingQuality;
import dev.armadeus.armalib.config.Configs;
import dev.armadeus.armalib.core.config.BooleanSetting;
import dev.armadeus.armalib.core.config.ConfigSpec;
import dev.armadeus.armalib.core.config.EnumSetting;
import dev.armadeus.armalib.core.config.IntSetting;
import dev.armadeus.armalib.core.config.Scope;
import dev.armadeus.armalib.core.config.Setting;
import dev.armadeus.armalib.core.config.StringListSetting;
import dev.armadeus.armalib.core.config.StringSetting;

import java.util.List;
import java.util.Locale;

public final class SoundstageConfigSpec implements SoundstageSettings {

    public static final ConfigSpec SPEC;
    private static final Values VALUES;

    static {
        ConfigSpec.Builder b = ConfigSpec.builder(SettingIds.SPEC, Scope.COMMON);
        VALUES = new Values(b);
        b.retire(Values.RETIRED);
        SPEC = Configs.register(SoundstageInit.MODID, b.build());
    }


    static final class Values {
        private static final SoundstageSettings D = new SoundstageSettings() {};
        // Keys 1.0.x wrote for what 1.1.0 removed: an older file loses them without a warning at every start.
        static final String[] RETIRED = {"video.imageDisplaySeconds", "video.downloadFfmpeg",
                "sources.enableLiveInput"};
        private static final String GROUP = "gui.soundstage.server_settings.group.";
        private static final String TITLE = "gui.soundstage.server_settings.";

        private static void mark(Setting<?> setting, String group, String title, Setting.Applies applies) {
            setting.editable(2).group(GROUP + group).title(TITLE + title).applies(applies);
        }

        final StringSetting oauthRefreshToken;
        final StringSetting vrOauthRefreshToken;
        final StringSetting poToken;
        final StringSetting visitorData;
        final BooleanSetting allowYoutubeSearch;
        final StringListSetting youtubeClients;
        final StringSetting youtubeCipherAddress;
        final StringSetting youtubeCipherPassword;

        final BooleanSetting enableYoutube;
        final BooleanSetting enableSoundCloud;
        final BooleanSetting enableBandcamp;
        final BooleanSetting enableVimeo;
        final BooleanSetting enableTwitch;
        final BooleanSetting enableHttp;
        final BooleanSetting allowPrivateNetworkHosts;
        final BooleanSetting enableMediaFolder;
        final EnumSetting<ResamplingQuality> resamplingQuality;
        final IntSetting reachCap;

        final BooleanSetting enableVideo;
        final IntSetting maxVideoHeight;
        final IntSetting maxPlayerKbps;
        final IntSetting maxUploadKbps;
        final IntSetting maxPicturesEncoding;
        final StringListSetting encodersOff;

        final StringListSetting urlAllowPatterns;
        final StringListSetting urlDenyPatterns;

        final IntSetting maxPlaylistTracks;
        final IntSetting maxQueueSize;
        final IntSetting maxPlayingReceivers;

        final StringSetting hive365Key;
        final StringSetting voteServerName;

        Values(ConfigSpec.Builder b) {
            for (String group : new String[]{"sources", "sound", "video", "limits", "filters", "stations"}) {
                b.groupHelp(GROUP + group, GROUP + group + ".help");
            }
            b.push("general");
            oauthRefreshToken = b.define("oauthRefreshToken", D.oauthRefreshToken(), "YouTube OAuth Refresh Token");
            oauthRefreshToken.secret();
            vrOauthRefreshToken = b.define("vrOauthRefreshToken", D.vrOauthRefreshToken(),
                    "YouTube OAuth Refresh Token of the Android VR client, which signs in apart from the Tv client.");
            vrOauthRefreshToken.secret();
            poToken = b.define("poToken", D.poToken(), "YouTube PO Token");
            poToken.secret();
            visitorData = b.define("visitorData", D.visitorData(), "YouTube Visitor Data");
            visitorData.secret();
            allowYoutubeSearch = b.define("allowYoutubeSearch", D.allowYoutubeSearch(), "Allow YouTube Search");
            youtubeClients = b.defineList("youtubeClients", D.youtubeClients(),
                    "Which YouTube clients to try, in order, by youtube-source class name.",
                    "YouTube periodically breaks one client or another, and a different order is the",
                    "usual fix. An unknown name is skipped with a warning.",
                    "The Tv client is appended automatically when an OAuth token is configured.");
            youtubeCipherAddress = b.define("youtubeCipherAddress", D.youtubeCipherAddress(),
                    "The address of a YouTube cipher service you run, such as http://localhost:8001 for yt-cipher.",
                    "It reads YouTube's player script in this server's place, for when YouTube changes that script",
                    "before this server can read it. Empty, the default, uses none. Only http and https addresses;",
                    "since you choose it, it may be on this machine or your own network. It is sent YouTube's",
                    "player script address, each stream's address and the codes that unlock it, and nothing about",
                    "players. A change applies to videos started after it.");
            youtubeCipherPassword = b.define("youtubeCipherPassword", D.youtubeCipherPassword(),
                    "The password the cipher service asks for (yt-cipher's API_TOKEN), sent with each request to",
                    "it. Empty for a service with none. Kept on this server only.");
            youtubeCipherPassword.secret();
            b.pop();
            mark(allowYoutubeSearch, "sources", "youtube_search", Setting.Applies.NOW);
            mark(youtubeClients, "sources", "youtube_clients", Setting.Applies.NOW);
            youtubeClients.choices(SettingChecks.YOUTUBE_CLIENT_CANDIDATES).ordered()
                    .check(list -> SettingChecks.youtubeClients(list, AudioSourceRegistry::isClientName));
            mark(youtubeCipherAddress, "sources", "youtube_cipher", Setting.Applies.NOW);
            youtubeCipherAddress.check(SettingChecks::cipherAddress);
            mark(youtubeCipherPassword, "sources", "youtube_cipher_password", Setting.Applies.NOW);
            youtubeCipherPassword.check(SettingChecks::text);

            b.push("sources", "Which audio sources players are allowed to load from.");
            enableYoutube = b.define("enableYoutube", D.enableYoutube(), "Allow YouTube links");
            enableSoundCloud = b.define("enableSoundCloud", D.enableSoundCloud(), "Allow SoundCloud links");
            enableBandcamp = b.define("enableBandcamp", D.enableBandcamp(), "Allow Bandcamp links");
            enableVimeo = b.define("enableVimeo", D.enableVimeo(), "Allow Vimeo links");
            enableTwitch = b.define("enableTwitch", D.enableTwitch(), "Allow Twitch stream links");
            enableHttp = b.define("enableHttp", D.enableHttp(),
                    "Allow arbitrary direct HTTP(S) media URLs.",
                    "OFF by default, and the only source that is. Every other source resolves through a",
                    "known platform's API; this one makes the SERVER fetch whatever URL a player types,",
                    "which can be used to probe hosts only the server can reach (other containers, the",
                    "local network, cloud metadata endpoints). Enable only on a trusted player base, and",
                    "preferably alongside urlAllowPatterns.");
            allowPrivateNetworkHosts = b.define("allowPrivateNetworkHosts", D.allowPrivateNetworkHosts(),
                    "Permit direct HTTP URLs that resolve to loopback, private, or link-local addresses,",
                    "for operators only: other players are always refused, including through redirects",
                    "and playlists. Only consulted when enableHttp is true. Leave false unless you are",
                    "deliberately streaming from another machine on the same LAN.");
            enableMediaFolder = b.define("enableMediaFolder", D.enableMediaFolder(),
                    "Allow media:<name> to play a file from the soundstage-media folder in the server's",
                    "directory (in singleplayer, the game directory). A player names a file directly in",
                    "that folder and nothing else: no paths, no subfolders, no hidden files.");
            b.pop();
            mark(enableYoutube, "sources", "enable_youtube", Setting.Applies.NOW);
            mark(enableSoundCloud, "sources", "enable_soundcloud", Setting.Applies.NOW);
            mark(enableBandcamp, "sources", "enable_bandcamp", Setting.Applies.NOW);
            mark(enableVimeo, "sources", "enable_vimeo", Setting.Applies.NOW);
            mark(enableTwitch, "sources", "enable_twitch", Setting.Applies.NOW);
            mark(enableHttp, "sources", "direct_links", Setting.Applies.NOW);
            mark(allowPrivateNetworkHosts, "sources", "private_network", Setting.Applies.NOW);
            allowPrivateNetworkHosts.requires(enableHttp);
            mark(enableMediaFolder, "sources", "media_folder", Setting.Applies.NOW);

            b.push("sound", "How the server makes the sound it sends.");
            resamplingQuality = b.defineEnum("resamplingQuality", D.resamplingQuality(),
                    "How carefully the server converts music and radio recorded at a rate other than 48 kHz",
                    "(44.1 kHz, as most are): LOW, MEDIUM or HIGH. Higher keeps more of the treble and costs the",
                    "server's processor more. A change applies from the next track.");
            reachCap = b.defineInRange("reachCap", D.reachCap(), ReachLimit.OFF, ReachLimit.MAX,
                    "How far, in blocks, any receiver's sound may carry: 16 to 1024, or 0 for no limit, where each",
                    "system carries as far as it would outdoors. A system still loud at the limit fades out before",
                    "it rather than stopping there. The server sends a receiver's sound to every player within",
                    "this distance who could hear it, so a larger limit sends more.");
            b.pop();
            mark(resamplingQuality, "sound", "resampling_quality", Setting.Applies.NOW);
            mark(reachCap, "sound", "reach_cap", Setting.Applies.NOW);
            reachCap.check(SettingChecks::reachCap);
            resamplingQuality.choices(SettingChecks.RESAMPLING_STEPS);
            for (ResamplingQuality step : ResamplingQuality.values()) {
                resamplingQuality.label(step, TITLE + "resampling_quality." + step.name().toLowerCase(Locale.ROOT));
            }

            b.push("video",
                    "How the server makes video for screens. FFmpeg's libraries, when the server needs them, are",
                    "set on the Video and audio decoders page under Server settings.");
            enableVideo = b.define("enableVideo", D.enableVideo(),
                    "Whether screens show video. On by default. Off, a display shows what is playing",
                    "instead of a picture; the sound is the same either way.");
            maxVideoHeight = b.defineInRange("maxVideoHeight", D.maxVideoHeight(), 144, 1080,
                    "Largest picture sent to screens, as the height of a 16:9 picture; a wider or",
                    "narrower one may have as many pixels. It bounds the copies the server makes and the version",
                    "picked from a source with several; a film every viewer can show is sent as it is. Larger costs",
                    "every viewer more.");
            maxPicturesEncoding = b.defineInRange("maxPicturesEncoding", D.maxPicturesEncoding(), 0, 1024,
                    "Most receivers showing video at once. 0, the default, lets the server start another",
                    "whenever it has room. A receiver waiting its turn plays the sound, and its displays",
                    "show what is playing until its picture can start.");
            maxPlayerKbps = b.defineInRange("maxPlayerKbps", D.maxPlayerKbps(), 0, 100_000,
                    "The most a picture may send each player, in kilobits a second. 0, the default, sets",
                    "none. A source with several versions (a YouTube format, a Twitch quality, a library's",
                    "own smaller stream) sends a smaller one; a file with one version is converted to fit.",
                    "The server's processor converts pictures of 1080 lines or fewer only; a larger one",
                    "needs its graphics card, or plays with sound only and the displays say why.");
            maxUploadKbps = b.defineInRange("maxUploadKbps", D.maxUploadKbps(), 0, 10_000_000,
                    "The most every picture together may send from this server, in kilobits a second, for",
                    "every receiver and every player. 0, the default, sets none. Set it below your upload",
                    "speed, leaving room for the game itself: sound is never counted or held back. Pictures",
                    "that would go over are sent in a smaller version or converted to fit, as maxPlayerKbps",
                    "does; where neither can be done, the displays say the server can't keep up.");
            encodersOff = b.defineList("encodersOff", List.of(),
                    "Encoders this server does not make copies with, by name: the graphics card's, such as nvenc,",
                    "and the processor's, such as libavcodec, openh264 or ffmpeg-pack. Video Decoders lists them.",
                    "The processor's make pictures of 1080 lines or fewer when no graphics card encoder fits; the",
                    "codec pack's only once an operator agreed to its licence.");
            b.pop();
            // Changed in game from the Video Decoders page, not as a line of the settings page.
            encodersOff.editable(2).unlisted().check(SettingChecks::encoderNames);
            encodersOff.alias("video.softwareEncodersOff");
            mark(enableVideo, "video", "enable_video", Setting.Applies.NOW);
            mark(maxVideoHeight, "video", "max_video_height", Setting.Applies.NOW);
            maxVideoHeight.choices(SettingChecks.HEIGHT_STEPS);
            for (String height : SettingChecks.HEIGHT_STEPS) maxVideoHeight.label(Integer.parseInt(height),
                    height + "p");
            mark(maxPicturesEncoding, "video", "max_pictures", Setting.Applies.NOW);
            mark(maxPlayerKbps, "video", "max_player_kbps", Setting.Applies.NOW);
            maxPlayerKbps.unit("kbps");
            mark(maxUploadKbps, "video", "max_upload_kbps", Setting.Applies.NOW);
            maxUploadKbps.unit("kbps");

            b.push("filters",
                    "Regex filters applied to the links players ask to play, before they are resolved.",
                    "If allow is non-empty a URL must match at least one entry to be accepted, and deny",
                    "is not consulted. If allow is empty, any URL is accepted unless it matches deny.",
                    "Patterns are matched against the whole URL, case-insensitively. An address an operator",
                    "types in game for an add-on, such as a media library's, is not filtered.");
            urlAllowPatterns = b.defineList("urlAllowPatterns", D.urlAllowPatterns(),
                    "Example: [\"^https://(www\\\\.)?youtube\\\\.com/.*\"]");
            urlDenyPatterns = b.defineList("urlDenyPatterns", D.urlDenyPatterns(), "Example: [\".*\\\\.exe$\"]");
            b.pop();
            mark(urlAllowPatterns, "filters", "allow_patterns", Setting.Applies.NOW);
            urlAllowPatterns.check(SettingChecks::patterns);
            mark(urlDenyPatterns, "filters", "deny_patterns", Setting.Applies.NOW);
            urlDenyPatterns.check(SettingChecks::patterns);

            b.push("limits", "Bounds on queues, and on how many receivers may play at once.");
            maxPlaylistTracks = b.defineInRange("maxPlaylistTracks", D.maxPlaylistTracks(), 1, 1000,
                    "Most tracks one playlist link may enqueue. A watch URL carrying '&list=' or a search",
                    "result queues only the track the player actually selected, so this applies to genuine",
                    "playlist links.");
            maxQueueSize = b.defineInRange("maxQueueSize", D.maxQueueSize(), 1, SoundstageSettings.MAX_QUEUE_SIZE,
                    "Most tracks a single receiver may hold queued at once.");
            maxPlayingReceivers = b.defineInRange("maxPlayingReceivers", D.maxPlayingReceivers(), 0, 1024,
                    "Most receivers and party boxes that may play at once on this server; 0 means no limit.",
                    "Each one playing decodes, encodes and streams audio to everyone nearby, and fetches from",
                    "its source. A player asked to start one beyond this is told to stop another first.");
            b.pop();
            mark(maxPlaylistTracks, "limits", "max_playlist", Setting.Applies.NOW);
            mark(maxQueueSize, "limits", "max_queue", Setting.Applies.NOW);
            mark(maxPlayingReceivers, "limits", "max_playing", Setting.Applies.NOW);

            b.push("stations", "Votes on a featured station's screens. Left empty, each player's own game sends their",
                    "votes to the station under the name they chose, and this server sends nothing.");
            hive365Key = b.define("hive365Key", D.hive365Key(),
                    "A Hive365 API key, given by Hive365 to servers that name their players with the server's",
                    "name. With it and serverName set, this server sends its players' votes itself, each under",
                    "the player's account name and the server's name. Kept on this server only.");
            hive365Key.secret();
            voteServerName = b.define("serverName", D.voteServerName(),
                    "The name this server's players' votes carry, such as \"Example SMP\": letters, digits,",
                    "spaces and punctuation, at most 32 characters. Used only with hive365Key.");
            mark(voteServerName, "stations", "vote_server_name", Setting.Applies.NOW);
            b.pop();
        }
    }

    @Override public String oauthRefreshToken() { return VALUES.oauthRefreshToken.get(); }
    @Override public String vrOauthRefreshToken() { return VALUES.vrOauthRefreshToken.get(); }
    @Override public String poToken() { return VALUES.poToken.get(); }
    @Override public String visitorData() { return VALUES.visitorData.get(); }
    @Override public boolean allowYoutubeSearch() { return VALUES.allowYoutubeSearch.get(); }
    @Override public boolean urlAllowed(String address) { return SoundstageConfig.isUrlAllowed(address,
            claimed -> false); }
    @Override public Object linkPolicy() { return SoundstageConfig.linkPolicy(); }

    @Override public boolean enableYoutube() { return VALUES.enableYoutube.get(); }
    @Override public boolean enableSoundCloud() { return VALUES.enableSoundCloud.get(); }
    @Override public boolean enableBandcamp() { return VALUES.enableBandcamp.get(); }
    @Override public boolean enableVimeo() { return VALUES.enableVimeo.get(); }
    @Override public boolean enableTwitch() { return VALUES.enableTwitch.get(); }
    @Override public boolean enableHttp() { return VALUES.enableHttp.get(); }
    @Override public boolean allowPrivateNetworkHosts() { return VALUES.allowPrivateNetworkHosts.get(); }
    @Override public boolean enableMediaFolder() { return VALUES.enableMediaFolder.get(); }
    @Override public ResamplingQuality resamplingQuality() { return VALUES.resamplingQuality.get(); }
    @Override public boolean enableVideo() { return VALUES.enableVideo.get(); }
    @Override public int maxVideoHeight() { return VALUES.maxVideoHeight.get(); }
    @Override public int maxPicturesEncoding() { return VALUES.maxPicturesEncoding.get(); }
    @Override public List<String> encodersOff() { return VALUES.encodersOff.get(); }
    @Override public int maxPlayerKbps() { return VALUES.maxPlayerKbps.get(); }
    @Override public int maxUploadKbps() { return VALUES.maxUploadKbps.get(); }
    @Override public int reachCap() { return VALUES.reachCap.get(); }

    @Override public int maxPlaylistTracks() { return VALUES.maxPlaylistTracks.get(); }
    @Override public int maxQueueSize() { return VALUES.maxQueueSize.get(); }
    @Override public int maxPlayingReceivers() { return VALUES.maxPlayingReceivers.get(); }
    @Override public String hive365Key() { return VALUES.hive365Key.get(); }
    @Override public String voteServerName() { return VALUES.voteServerName.get(); }

    @Override
    public void setOauthRefreshToken(String token) {
        VALUES.oauthRefreshToken.set(token);
        save();
    }

    @Override
    public void setVrOauthRefreshToken(String token) {
        VALUES.vrOauthRefreshToken.set(token);
        save();
    }

    public static void save() {
        SettingsFiles.save(SPEC);
    }

    @Override
    public List<String> youtubeClients() {
        return VALUES.youtubeClients.get();
    }

    @Override public String youtubeCipherAddress() { return VALUES.youtubeCipherAddress.get(); }
    @Override public String youtubeCipherPassword() { return VALUES.youtubeCipherPassword.get(); }

    @Override
    public List<String> urlAllowPatterns() {
        return VALUES.urlAllowPatterns.get();
    }

    @Override
    public List<String> urlDenyPatterns() {
        return VALUES.urlDenyPatterns.get();
    }
}
