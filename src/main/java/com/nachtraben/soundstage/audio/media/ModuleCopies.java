package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.ModuleMedia;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.backend.Plan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

// A film the media module reads, as its track's runs see it; each kind says where a run reads the film from.
abstract class ModuleCopies implements CopyRuns.Source {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private final CopyRuns runs;
    private final TrackAudioChoice audio;
    private final ModuleMedia module;
    private final MediaProbe media;
    private final String describes;

    ModuleCopies(CopyRuns runs, TrackAudioChoice audio, ModuleMedia module, String describes) {
        this.runs = runs;
        this.audio = audio;
        this.module = module;
        this.media = module.probe();
        this.describes = describes;
    }

    // A run of the film with the sound track at soundIndex, -1 for none.
    abstract CopyRun run(int soundIndex, boolean picture) throws IOException;

    // Before each run that carries the picture.
    void pictureStarts() {
    }

    final MediaProbe media() {
        return media;
    }

    @Override
    public final boolean hasSurroundTrack() {
        return media.withAudio(audio.key()).surroundSound().isPresent();
    }

    @Override
    public final int pictureLines() {
        return media.hasVideo() ? media.videoHeight() : 0;
    }

    @Override
    public final Plan.Source planSource() {
        return Plan.Source.of(media, true);
    }

    @Override
    public final CopyRun start(long startMillis, CopyRuns.Sizing sizing, boolean surround, boolean picture)
            throws IOException {
        MediaProbe picked = media.withAudio(audio.key());
        boolean passes = picture && runs.runPassesThrough();
        if (picture) pictureStarts();
        PictureSize.Copy size = picture ? sizing.copy(media.pictureWidth(), media.videoHeight()) : null;
        int played = module.runSound(picked, surround, ModuleRun::decodable);
        if (played < 0 && (picked.sound().isPresent() || module.soundUnread())) {
            LOGGER.info("{} plays without its sound: this server has no decoder for it (neither FFmpeg's libraries "
                    + "nor the allowed codec pack).", describes);
            audio.undecodable();
        }
        if (passes) runs.tellPassingThrough(media.pictureWidth(), media.videoHeight());
        CopyRun run = run(played, picture);
        return picture && !passes ? runs.copying(this, run, size) : run;
    }

    @Override
    public final boolean hasVideo() {
        return media.hasVideo();
    }

    @Override
    public final Passthrough.Decision passthrough() {
        VideoSink sink = runs.videoSink();
        return sink == null ? null : sink.passthrough(media, true);
    }

    @Override
    public final PictureSize.Copy fullSize(PictureSize.Target target, int capHeight) {
        return target.copy(media.pictureWidth(), media.videoHeight(), capHeight);
    }

    @Override
    public final double statedFrameRate() {
        return media.videoFrameRate();
    }
}
