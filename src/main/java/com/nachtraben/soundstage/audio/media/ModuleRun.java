package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.ModuleFeed;
import com.nachtraben.soundstage.core.video.ModuleSound;
import com.nachtraben.soundstage.core.video.ModuleSoundFormats;
import com.nachtraben.soundstage.core.video.SurroundTap;
import com.nachtraben.soundstage.core.video.RunListener;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;
import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armaweave.media.AudioDecoder;
import dev.armadeus.armaweave.media.AudioDecoderConfig;
import dev.armadeus.armaweave.media.DecoderProvider;
import dev.armadeus.armaweave.media.MediaException;
import dev.armadeus.armaweave.media.container.ByteSource;
import dev.armadeus.armaweave.media.container.ContainerReader;
import dev.armadeus.armaweave.media.container.MediaTrack;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.SUSPICIOUS;

// A file's sound and picture, or a stream's separate picture and sound, read by the media module in the server.
// Nothing is encoded.
final class ModuleRun implements CopyRun {

    // FFmpeg's libavformat in the server's decoder process, for the containers the module's own demuxers do not read,
    // opened under the server's decoder list.
    static final ContainerReader OTHERS = (file, clock) -> {
        try {
            return ServerDecoders.of(ArmaMedia.host()).containers().open(file, clock);
        } catch (MediaException e) {
            throw new IOException(e.getMessage(), e);
        }
    };

    private static final long ASKED = Long.MIN_VALUE;

    interface Opener {
        ByteSource open() throws IOException;
    }

    interface Feeds {
        ModuleFeed open(long startMillis, BooleanSupplier stopped) throws IOException;
    }

    private final Feeds feeds;
    private final String name;
    private final long startMillis;
    private final List<Closeable> owned = new CopyOnWriteArrayList<>();
    private volatile boolean abandoned;

    ModuleRun(Opener opener, int soundIndex, boolean picture, String name) {
        this((startMillis, stopped) -> ModuleFeed.open(opener.open(), soundIndex, picture, startMillis, stopped,
                OTHERS),
                name);
    }

    ModuleRun(Feeds feeds, String name) {
        this(feeds, ASKED, name);
    }

    // A run that starts at startMillis whatever the track asks, as a live stream's starts at its live start.
    ModuleRun(Feeds feeds, long startMillis, String name) {
        this.feeds = feeds;
        this.startMillis = startMillis;
        this.name = name;
    }

    @Override
    public long startsAt(long askedMillis) {
        return startMillis == ASKED ? askedMillis : startMillis;
    }

    @Override
    public Playing play(RunListener listener, AudioProcessingContext context, long startMillis,
                        String describes, LongSupplier madeMillis, SurroundTap tap) throws IOException {
        ModuleFeed feed = feeds.open(startMillis, () -> abandoned);
        ModuleFeed.Sound sound;
        try {
            MediaTrack track = feed.soundTrack();
            sound = ModuleSound.open(context, track, tap, ModuleRun::openDecoder);
        } catch (IOException | RuntimeException | LinkageError e) {
            feed.close();
            throw e instanceof IOException io ? io : new IOException("the sound of " + name + " can't be read", e);
        }
        return new Playing() {
            @Override
            public void provide() throws Exception {
                try {
                    feed.run(sound, listener);
                } catch (IOException e) {
                    throw new FriendlyException("The file could not be read.", SUSPICIOUS, e);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
                sound.close();
                feed.close();
                release();
            }
        };
    }

    // The media module's audio decoders, for the sound LavaPlayer has none for; its process starts on first use.
    private static AudioDecoder openDecoder(AudioDecoderConfig config) throws IOException {
        try {
            return ServerDecoders.of(ArmaMedia.host()).openAudio(config);
        } catch (MediaException e) {
            throw new IOException("the media module could not decode " + config.codec() + " sound: " + e.getMessage(),
                    e);
        }
    }

    // False when the sound needs one of the media module's decoders and this server has none for it.
    static boolean decodable(MediaTrack track) {
        if (track == null || !ModuleSoundFormats.byModule(track.codecId, track.channels)) return true;
        try {
            return ServerDecoders.of(ArmaMedia.host()).supports(ModuleSound.moduleConfig(track))
                    != DecoderProvider.Support.NO;
        } catch (MediaException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Override
    public ModuleRun owning(Closeable closeable) {
        owned.add(closeable);
        if (abandoned) release();
        return this;
    }

    private void release() {
        for (Closeable closeable : owned) {
            if (!owned.remove(closeable)) continue;
            try {
                closeable.close();
            } catch (IOException | RuntimeException ignored) {
            }
        }
    }

    @Override
    public void abandon() {
        abandoned = true;
        release();
    }

    @Override
    public boolean isAbandoned() {
        return abandoned;
    }

    @Override
    public void close() {
        abandoned = true;
        release();
    }
}
