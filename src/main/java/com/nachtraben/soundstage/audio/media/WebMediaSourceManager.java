package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.AudioSourceSettings;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.ScreenedHttpSource;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.ModuleMedia;
import com.nachtraben.soundstage.core.video.RangedReader;
import com.nachtraben.soundstage.core.video.ScreenedTransport;
import com.nachtraben.soundstage.core.video.WebFile;
import com.nachtraben.soundstage.core.video.WebFileSource;
import com.nachtraben.soundstage.core.video.WebMediaFetch;
import com.nachtraben.soundstage.core.video.backend.CopyPlanner;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDescriptor;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioTrack;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.Units;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.armadeus.armaweave.embed.ResourceRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInput;
import java.io.IOException;
import java.net.URI;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;

public final class WebMediaSourceManager extends ScreenedHttpSource {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    interface Streaming {
        // Null when the module's own demuxers do not read the file's container; IOException when they do but can't.
        default ModuleMedia module(WebFile file) throws IOException {
            try (WebFileSource source = file.source()) {
                return ModuleMedia.read(source);
            }
        }

        // MPEG-TS and WAVE in Java, any other container through FFmpeg's reader; null when nothing here reads it.
        default ModuleMedia other(WebFile file) throws IOException {
            try (WebFileSource source = file.source()) {
                return ModuleMedia.readOther(source, ModuleRun.OTHERS);
            }
        }

        default CopyRun moduleRun(WebFile file, String name, int soundIndex, boolean picture) {
            return new ModuleRun(file::source, soundIndex, picture, name);
        }
    }

    private static final Streaming REAL = new Streaming() {
    };

    private final Streaming streaming;
    private final CopyPlanner planner;
    private final URI origin;
    private final RangedReader.Ask originAsk;

    public WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach) {
        this(admitted, reach, REAL, ServerEncoders.PLANNER);
    }

    // A player's web links, under the server's rules for them (ScreenedHttpSource).
    public WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach, AudioSourceSettings players) {
        this(admitted, reach, REAL, ServerEncoders.PLANNER, players, null, RangedReader.Ask.NONE);
    }

    WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach, CopyPlanner planner) {
        this(admitted, reach, REAL, planner);
    }

    WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach, Streaming streaming, CopyPlanner planner) {
        this(admitted, reach, streaming, planner, null, null, RangedReader.Ask.NONE);
    }

    // A library's source: its ask goes with every request to the origin of `origin`, and to no other.
    WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach, URI origin, RangedReader.Ask ask) {
        this(admitted, reach, REAL, ServerEncoders.PLANNER, null, origin, ask);
    }

    private WebMediaSourceManager(boolean admitted, ScreenedTransport.Reach reach, Streaming streaming,
            CopyPlanner planner,
                                  AudioSourceSettings players,
                                  URI origin, RangedReader.Ask ask) {
        super(admitted, reach, players);
        this.streaming = streaming;
        this.planner = planner;
        this.origin = origin;
        this.originAsk = ask;
    }

    @Override
    public RangedReader.Ask ask(URI url) {
        return origin != null && WebMediaFetch.sameOrigin(origin, url) ? originAsk : RangedReader.Ask.NONE;
    }

    // How this source's tracks plan their copies: the server's encoders, or a test's own.
    CopyPlanner planner() {
        return planner;
    }

    Streaming streaming() {
        return streaming;
    }

    WebFile file(URI url, String name) throws IOException {
        RangedReader reader = reader(url);
        return new WebFile(reader::open, name);
    }

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        return loadItem(manager, reference, true);
    }

    // A library that states the length lets its file go unmeasured: the library may shape what nothing here reads.
    AudioItem loadItem(AudioPlayerManager manager, AudioReference reference, boolean measure) {
        AudioItem item = super.loadItem(manager, reference);
        if (measure && item instanceof WebMediaTrack track && track.isHls() && track.getInfo().isStream) {
            return measuredHls(track);
        }
        if (measure && item instanceof WebMediaTrack track && track.soundThroughRuns()
                && track.getInfo().length == Units.DURATION_MS_UNKNOWN) {
            return measured(track);
        }
        return item;
    }

    // A playlist that has ended is a film to skip through, not a stream: it gets its length and can be seeked.
    private AudioTrack measuredHls(WebMediaTrack track) {
        AudioTrackInfo info = track.getInfo();
        URI url = WebMediaTrack.fetchable(info.identifier);
        if (url == null) return track;
        long length;
        try {
            ResourceRequest request = ResourceRequest.builder(requestAddress(url), ResourceRequest.Destination.VIDEO)
                    .build();
            length = HlsReader.endedLengthMillis(hlsLoader(url), request);
        } catch (IOException | RuntimeException e) {
            return track;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return track;
        }
        if (length <= 0) return track;
        AudioTrackInfo ended = new AudioTrackInfo(info.title, info.author, length, info.identifier, false, info.uri,
                info.artworkUrl, info.isrc);
        return new WebMediaTrack(ended, track.getContainerTrackFactory(), this);
    }

    private AudioTrack measured(WebMediaTrack track) {
        AudioTrackInfo info = track.getInfo();
        URI url = WebMediaTrack.fetchable(info.identifier);
        if (url == null) throw new FriendlyException("That URL cannot be played.", COMMON, null);
        String name = "web media file from " + url.getHost();
        try {
            ModuleMedia read;
            WebMediaFetch.Validators seen;
            try (WebFile file = file(url, name)) {
                read = streaming.module(file);
                if (read == null) read = streaming.other(file);
                seen = file.validators();
            }
            if (read == null) {
                LOGGER.warn("Nothing on this server reads {}. {}", name, LoadFailureMessage.UNPLAYABLE_TYPE_HINT);
                throw new FriendlyException(LoadFailureMessage.UNPLAYABLE_TYPE, COMMON, null);
            }
            MediaProbe media = read.probe();
            if (!media.hasVideo() && !media.hasAudio()) {
                throw new FriendlyException("That file has no picture or sound to play.", COMMON, null);
            }
            long length = media.durationMillis() == MediaProbe.UNKNOWN_DURATION
                    ? Units.DURATION_MS_UNKNOWN : media.durationMillis();
            // A file of stated size is a file even when its length is unknown: it ends, and is not dialled again.
            boolean stream = length == Units.DURATION_MS_UNKNOWN && (seen == null || seen.total() < 0);
            AudioTrackInfo measured = new AudioTrackInfo(info.title, info.author, length, info.identifier,
                    stream, info.uri, info.artworkUrl, info.isrc);
            return new WebMediaTrack(measured, track.getContainerTrackFactory(), this);
        } catch (IOException e) {
            throw new FriendlyException("That video could not be read.", COMMON, e);
        }
    }

    @Override
    protected AudioTrack createTrack(AudioTrackInfo trackInfo, MediaContainerDescriptor containerDescriptor) {
        return new WebMediaTrack(trackInfo, containerDescriptor, this);
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) throws IOException {
        AudioTrack decoded = super.decodeTrack(trackInfo, input);
        return decoded instanceof HttpAudioTrack http
                ? new WebMediaTrack(trackInfo, http.getContainerTrackFactory(), this) : decoded;
    }
}
