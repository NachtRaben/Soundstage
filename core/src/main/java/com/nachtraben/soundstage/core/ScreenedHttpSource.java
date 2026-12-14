package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.video.HttpTransport;
import com.nachtraben.soundstage.core.video.JudgedLinks;
import com.nachtraben.soundstage.core.video.RangedReader;
import com.nachtraben.soundstage.core.video.RangedStream;
import com.nachtraben.soundstage.core.video.ReadBound;
import com.nachtraben.soundstage.core.video.ScreenedTransport;
import com.nachtraben.soundstage.core.video.SilentVideoProbe;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.nachtraben.soundstage.core.video.WebMediaLoader;
import com.sedmelluq.discord.lavaplayer.container.MediaContainer;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDescriptor;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDetection;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDetectionResult;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerHints;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerProbe;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerRegistry;
import com.sedmelluq.discord.lavaplayer.container.playlists.M3uPlaylistContainerProbe;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.io.HttpInterface;
import com.sedmelluq.discord.lavaplayer.tools.io.SeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.info.AudioTrackInfoBuilder;
import com.sedmelluq.discord.lavaplayer.track.info.AudioTrackInfoProvider;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;
import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.SUSPICIOUS;

public class ScreenedHttpSource extends HttpAudioSourceManager {

    public static final String ADMITTED_SOURCE_NAME = "soundstage-http-admitted";
    // A load reads a file's first blocks and a playlist whole: playlists people link run to a few hundred KiB.
    static final long DETECT_BYTES = 2L << 20;
    static final Duration DETECT_TIME = Duration.ofSeconds(10);

    private final boolean admitted;
    private final HttpTransport transport;
    private final HttpTransport hlsTransport;
    private final AudioSourceSettings players;
    private final Predicate<URI> links;

    // players: the server's rules for a player's links, held for every address one leads to; null for a source no
    // player's link reaches, such as a library's, which its reach alone bounds.
    public ScreenedHttpSource(boolean admitted, ScreenedTransport.Reach reach, AudioSourceSettings players) {
        super(registry());
        this.admitted = admitted;
        this.players = players;
        this.links = players == null ? RangedReader.SCREENED_ONLY : hop -> AudioSourceRegistry.hopAllowed(players, hop);
        this.transport = ScreenedTransport.of(reach, false);
        this.hlsTransport = ScreenedTransport.of(reach, true);
    }

    // Every read goes through this source's transports; LavaPlayer's own client is never asked for one.
    @Override
    public HttpInterface getHttpInterface() {
        throw new UnsupportedOperationException("a web source reads through its screened transport");
    }

    public HttpTransport transport() {
        return transport;
    }

    // What this source sends the origin of url with each request: nothing for a web source of its own.
    public RangedReader.Ask ask(URI url) {
        return RangedReader.Ask.NONE;
    }

    // The rule for every address a track's reads are redirected to, and every address a playlist names.
    public Predicate<URI> links() {
        return links;
    }

    // Every address a read asks, its own included, in the form it is fetched in, each judged once per set of rules.
    public RangedReader reader(URI url) {
        return new RangedReader(transport, url, ask(url), judged());
    }

    // Web HLS: every playlist and piece through the transport that keeps a stream's cookies. The stream's own user name
    // and password go as a header to its own origin, the loader's requests never naming them.
    public WebMediaLoader hlsLoader(URI stream) {
        Link link = stream == null ? null : Link.parse(stream.toString());
        String authorization = link == null ? null : link.authorization();
        if (authorization == null) return new WebMediaLoader(hlsTransport, this::ask, judged());
        Map<String, String> credentials = Map.of("Authorization", authorization);
        return new WebMediaLoader(hlsTransport, at -> {
            RangedReader.Ask own = ask(at);
            return link.sameOrigin(Link.parse(at.toString())) ? own.with(credentials) : own;
        }, judged());
    }

    // The address a stream's requests name: the judged link, with no user name for any error to quote.
    public static String requestAddress(URI address) {
        Link link = address == null ? null : Link.parse(address.toString());
        return link == null ? String.valueOf(address) : link.judged();
    }

    private Predicate<URI> judged() {
        return players == null ? links : new JudgedLinks(links, players::linkPolicy);
    }

    public static boolean isHls(MediaContainerDescriptor container) {
        return container != null && container.probe instanceof ScreenedM3uProbe
                && (ScreenedM3uProbe.HLS_INNER.equals(container.parameters)
                || ScreenedM3uProbe.HLS_OUTER.equals(container.parameters));
    }

    @Override
    public String getSourceName() {
        return admitted ? ADMITTED_SOURCE_NAME : super.getSourceName();
    }

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        if (admitted && !(reference instanceof AdmittedReference)) return null;
        AudioItem item = probe(reference);
        if (item instanceof AudioReference referral) {
            listed(referral);
            if (admitted) return AdmittedReference.of(referral);
        }
        return item;
    }

    // A redirect or playlist entry is offered to every source next, and the platform sources read no lists.
    private void listed(AudioReference referral) {
        if (players != null && referral.identifier != null && !players.urlAllowed(referral.identifier)) {
            throw new FriendlyException(LoadFailureMessage.REFUSED_LINK, COMMON, null);
        }
    }

    // LavaPlayer's own probe of a web address, reading through this source's reader.
    private AudioItem probe(AudioReference reference) {
        AudioReference http = getAsHttpReference(reference);
        if (http == null) return null;
        if (http.containerDescriptor != null) {
            return createTrack(AudioTrackInfoBuilder.create(reference, null).build(), http.containerDescriptor);
        }
        return handleLoadResult(detect(http));
    }

    private MediaContainerDetectionResult detect(AudioReference reference) {
        Link link = Link.parse(reference.identifier);
        if (link == null) throw new FriendlyException("Not a valid URL.", COMMON, null);
        URI url = URI.create(link.address());
        // A player's link hands a redirect back to every source, as LavaPlayer's own probe did; a library's follows it.
        RangedReader reader = players == null ? reader(url) : reader(url).unfollowed();
        try (RangedStream stream = reader.stream()) {
            try {
                stream.open();
            } catch (WebMediaFetch.Moved moved) {
                return MediaContainerDetectionResult.refer(null, new AudioReference(moved.location().toString(), null));
            } catch (WebMediaFetch.Status refused) {
                if (refused.status() == 404) return null;
                throw new FriendlyException("That URL is not playable.", COMMON,
                        new IllegalStateException("Status code " + refused.status()));
            }
            MediaContainerHints hints = MediaContainerHints.from(stream.header("Content-Type"), null);
            // A playlist's probe reads its whole body, so what a load reads of a link is bounded in size and time.
            Bounded read = new Bounded(stream, new ReadBound(DETECT_BYTES, DETECT_TIME));
            return new MediaContainerDetection(containerRegistry, reference, read, hints).detectContainer();
        } catch (IOException e) {
            throw new FriendlyException("Connecting to the URL failed.", SUSPICIOUS, e);
        }
    }

    private static MediaContainerRegistry registry() {
        List<MediaContainerProbe> probes = new ArrayList<>();
        for (MediaContainerProbe probe : MediaContainer.asList()) {
            if (probe instanceof M3uPlaylistContainerProbe) {
                probes.add(new ScreenedM3uProbe());
            } else if (SilentVideoProbe.CONTAINERS.contains(probe.getName())) {
                probes.add(new SilentVideoProbe(probe));
            } else {
                probes.add(probe);
            }
        }
        return new MediaContainerRegistry(probes);
    }

    static final class ScreenedM3uProbe extends M3uPlaylistContainerProbe {
        static final String HLS_OUTER = "hls-outer";
        static final String HLS_INNER = "hls-inner";

        // A playlist is played by WebMediaTrack through the media module's reader, never by a LavaPlayer track.
        @Override
        public AudioTrack createTrack(String parameters, AudioTrackInfo trackInfo, SeekableInputStream inputStream) {
            if (HLS_INNER.equals(parameters) || HLS_OUTER.equals(parameters)) {
                throw new IllegalStateException("an HLS playlist plays through the server's media reader");
            }
            throw new IllegalArgumentException("Unsupported parameters: " + parameters);
        }
    }

    // A load's view of a link: what it reads is counted against its bound, while a skip or seek holds nothing.
    private static final class Bounded extends SeekableInputStream {
        private final SeekableInputStream inner;
        private final ReadBound bound;

        Bounded(SeekableInputStream inner, ReadBound bound) {
            super(inner.getContentLength(), inner.getMaxSkipDistance());
            this.inner = inner;
            this.bound = bound;
        }

        @Override
        public int read() throws IOException {
            bound.check();
            int b = inner.read();
            if (b >= 0) bound.took(1);
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            bound.check();
            int read = inner.read(buffer, offset, bound.allowance(length));
            if (read > 0) bound.took(read);
            return read;
        }

        @Override
        public long skip(long count) throws IOException {
            bound.check();
            return inner.skip(count);
        }

        @Override
        public int available() throws IOException {
            return inner.available();
        }

        @Override
        public long getContentLength() {
            return inner.getContentLength();
        }

        @Override
        public long getPosition() {
            return inner.getPosition();
        }

        @Override
        protected void seekHard(long position) throws IOException {
            bound.check();
            inner.seek(position);
        }

        @Override
        public boolean canSeekHard() {
            return inner.canSeekHard();
        }

        @Override
        public List<AudioTrackInfoProvider> getTrackInfoProviders() {
            return inner.getTrackInfoProviders();
        }
    }
}
