package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.VideoCapableTrack.PictureRetake;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.HlsReader;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureRoom;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.TwitchVariants;
import com.nachtraben.soundstage.core.video.VideoCodec;
import com.nachtraben.soundstage.core.video.backend.Plan;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import dev.armadeus.armaweave.media.hls.HlsVariant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

// A live or on-demand HLS stream, a Twitch channel's or a web playlist's, read by the media module's reader: its sound
// decoded here and its picture passed to the viewers as it is, never converted.
final class HlsPass implements CopyRuns.Source, AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final long SOUND_WAIT_MILLIS = 30_000;

    interface Opener {
        HlsReader open(Function<List<HlsVariant>, HlsVariant> chooser, int capHeight)
                throws IOException, InterruptedException;
    }

    private final String describes;
    private final CopyRuns runs;
    private final HlsReader reader;
    private final boolean picture;
    private boolean started;

    private HlsPass(String describes, CopyRuns runs, HlsReader reader, boolean picture) {
        this.describes = describes;
        this.runs = runs;
        this.reader = reader;
        this.picture = picture;
    }

    // With a picture, the rendition the room takes, pinned once open; without, the cheapest to fetch.
    static HlsPass open(String describes, CopyRuns runs, boolean picture, Opener opener)
            throws IOException, InterruptedException {
        int height = runs.formatHeight();
        PictureRoom room = room(runs.videoSink(), height);
        HlsReader reader = picture ? opener.open(variants -> TwitchVariants.choose(variants, height, room), height)
                : opener.open(TwitchVariants::soundOnly, 0);
        return new HlsPass(describes, runs, reader, picture);
    }

    // Opens the stream and plays it until it ends or stops; playing is told the stream while it plays, for its retakes.
    static void play(String describes, CopyRuns runs, LocalAudioTrackExecutor executor, boolean showing,
                     Opener opener, Consumer<HlsPass> playing) throws Exception {
        HlsPass pass;
        try {
            pass = open(describes, runs, showing, opener);
        } catch (FriendlyException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            if (runs.isStopped()) return;
            LOGGER.warn("{} could not be played: {}", describes, CopyRuns.reasons(e));
            throw new FriendlyException("That stream could not be played.", FriendlyException.Severity.SUSPICIOUS, e);
        }
        playing.accept(pass);
        try (pass) {
            if (runs.isStopped()) return;
            HlsVariant variant = pass.reader.variant();
            if (showing && !pass.hasVideo()) {
                LOGGER.info("{} plays with sound only: it offers no picture a viewer could decode.",
                        describes);
                runs.abandonPicture();
            } else if (showing) {
                LOGGER.info("{} passes its picture as it is{}.", describes,
                        variant == null ? "" : " from its " + variant.width() + "x" + variant.height() + " "
                                + variant.codecs() + " rendition");
            }
            runs.play(executor, pass);
        } finally {
            playing.accept(null);
        }
    }

    // A stream waiting for a screen, or one whose viewers changed, plays again: a live one from its edge, a seekable
    // one from where it is, by a seek.
    static PictureRetake retake(HlsPass playing, CopyRuns runs, boolean awaitingScreen, boolean seekable) {
        if (playing != null && !playing.live() && !seekable) return PictureRetake.NONE;
        VideoSink sink = runs.videoSink();
        boolean showing = sink != null && sink.hasScreens() && sink.wantsPicture()
                && SoundstageConfig.get().enableVideo();
        if (awaitingScreen) return !showing ? PictureRetake.NONE : seekable ? PictureRetake.SEEK : PictureRetake.REPLAY;
        return playing == null ? PictureRetake.NONE : runs.copyRetake(seekable);
    }

    // Every codec the watchers who reported can show at the screens' size, each viewer's share, and their smoothness.
    static PictureRoom room(VideoSink sink, int height) {
        if (sink == null) return new PictureRoom(EnumSet.allOf(VideoCodec.class), 0);
        Set<VideoCodec> shown = EnumSet.allOf(VideoCodec.class);
        shown.retainAll(sink.watchersShow(PictureSize.sixteenByNineWidth(height), height));
        return new PictureRoom(shown, Math.max(0, sink.bandwidthKbps()) * 1000, sink::watchersPlaySmoothly);
    }

    boolean live() {
        return reader.live();
    }

    // A live run starts at the reader's live start, a later one where the sound reached; on demand, where asked.
    @Override
    public CopyRun start(long startMillis, CopyRuns.Sizing sizing, boolean surround, boolean wanted) {
        boolean first = !started;
        started = true;
        long from = reader.live() ? reader.liveStartMillis(first) : startMillis;
        MediaProbe probe = reader.probe();
        boolean withPicture = wanted && hasVideo() && runs.runPassesThrough();
        if (withPicture) runs.tellPassingThrough(probe.pictureWidth(), probe.videoHeight());
        return new ModuleRun((at, stopped) -> reader.feed(withPicture, at, stopped), from, describes);
    }

    @Override
    public Passthrough.Decision passthrough() {
        VideoSink sink = runs.videoSink();
        MediaProbe probe = reader.probe();
        return sink == null ? null : Passthrough.asIs(sink.passthrough(probe, true), probe);
    }

    @Override
    public boolean hasSurroundTrack() {
        return reader.probe().surroundSound().isPresent();
    }

    @Override
    public boolean pictureOptional() {
        return true;
    }

    @Override
    public int pictureLines() {
        return hasVideo() ? reader.probe().videoHeight() : 0;
    }

    @Override
    public Plan.Source planSource() {
        return Plan.Source.of(reader.probe(), false);
    }

    @Override
    public boolean hasVideo() {
        MediaProbe probe = reader.probe();
        return picture && probe.hasVideo() && probe.videoCodec() != null;
    }

    @Override
    public PictureSize.Copy fullSize(PictureSize.Target target, int capHeight) {
        MediaProbe probe = reader.probe();
        if (!hasVideo()) return target.copy(0, 0, capHeight);
        return target.copy(probe.pictureWidth(), probe.videoHeight(), capHeight);
    }

    @Override
    public double statedFrameRate() {
        MediaProbe probe = reader.probe();
        return probe.hasVideo() && probe.videoFrameRate() > 0 ? probe.videoFrameRate() : 0;
    }

    @Override
    public boolean resizable() {
        return false;
    }

    @Override
    public CopyRuns.Next ended(CopyRuns.RunEnd end) throws IOException {
        if (end.producedSound()) return CopyRuns.Next.END;
        String failure = reader.failure();
        throw new IOException(describes + " played nothing" + (failure == null ? "" : ": " + failure));
    }

    @Override
    public void close() {
        reader.close();
    }
}
