package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.audio.video.SubtitleSource;
import com.nachtraben.soundstage.audio.video.VideoSink;
import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.video.AudioChoice;
import com.nachtraben.soundstage.core.video.CueSink;
import com.nachtraben.soundstage.core.video.FileSource;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.ModuleMedia;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.SubtitleChoice;
import com.nachtraben.soundstage.core.video.SubtitleReader;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.DelegatedAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import com.sedmelluq.discord.lavaplayer.track.playback.LocalAudioTrackExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;

public final class MediaFolderTrack extends DelegatedAudioTrack implements CopyTrack {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private final String name;
    private final MediaFolderSourceManager sourceManager;
    private final CopyRuns runs;
    private final TrackAudioChoice audio;

    MediaFolderTrack(AudioTrackInfo info, String name, MediaFolderSourceManager sourceManager) {
        super(info);
        this.name = name;
        this.sourceManager = sourceManager;
        this.runs = new CopyRuns("media file " + name, sourceManager.planner());
        this.audio = new TrackAudioChoice(info.identifier);
    }

    @Override
    public CopyRuns runs() {
        return runs;
    }

    @Override
    public TrackAudioChoice audio() {
        return audio;
    }

    @Override
    public PictureRetake applyAudio() {
        return audio.reapply() ? PictureRetake.SEEK : PictureRetake.NONE;
    }

    String name() {
        return name;
    }

    @Override
    public PictureRetake pictureRetake() {
        return runs.copyRetake(true);
    }

    @Override
    public void process(LocalAudioTrackExecutor executor) throws Exception {
        if (!SoundstageConfig.get().enableMediaFolder()) {
            throw new FriendlyException("Media files are turned off on this server.", COMMON, null);
        }
        Path file = MediaFolder.resolve(name).orElse(null);
        if (file == null) {
            LOGGER.warn("Media file {} is no longer in the media folder.", name);
            throw new FriendlyException("That media file is no longer in the media folder.", COMMON, null);
        }
        ModuleMedia module;
        MediaProbe media;
        boolean broken = false;
        InternalAudioTrack soundFile = null;
        try {
            module = sourceManager.module(file);
            soundFile = sourceManager.soundFileFor(file, module);
            if (module == null && soundFile == null) module = sourceManager.other(file);
            media = module == null ? null : module.probe();
        } catch (IOException e) {
            LOGGER.warn("Media file {} could not be read: {}", name, e.getMessage());
            module = null;
            media = null;
            broken = true;
        }
        if (soundFile != null) {
            LOGGER.info("Media file {} is a sound file; LavaPlayer plays it as it is.", name);
            runs.abandonPicture(NoPictureReason.NONE);
            processDelegate(soundFile, executor);
            return;
        }
        if (media == null) {
            LOGGER.info("{} plays with sound only: {}.", trackInfo.identifier, broken
                    ? "nothing on this server could read what it holds"
                    : "its type is read only through FFmpeg's libraries, which this server does not have");
            if (broken) audio.unread();
            runs.abandonPicture(NoPictureReason.UNREAD);
            processDelegate(sourceManager.readSoundOnly(file, name), executor);
            return;
        }
        if (!media.hasAudio() && !media.hasVideo()) {
            throw new FriendlyException("That media file has no sound or picture to play.", COMMON, null);
        }
        if (!media.hasAudio()) {
            LOGGER.info("Media file {} has no sound; its picture plays on a silent soundtrack.", name);
        }
        String key = audio.begin(media.audioChoices());
        String playing = AudioChoice.logName(key, media.audioChoices());
        int entries = media.audioEntries().size();
        media.withAudio(key).sound().ifPresent(sound -> LOGGER.info("Media file {} plays audio stream {}: "
                        + "{} {}, {}{}{}.", name, sound.index(), sound.channels(),
                sound.channels() == 1 ? "channel" : "channels",
                sound.language() == null ? "no language" : sound.language(),
                sound.channels() == 2 ? "" : ", mixed to stereo",
                entries > 1 ? ", " + playing + ", one of " + entries + " audio tracks" : ""));
        if (!media.hasVideo() || !runs.pictureMayCome()) runs.abandonPicture(NoPictureReason.NONE);
        runs.play(executor, new Copies(file, module));
    }

    private void startSubtitles(Path file, MediaProbe media) {
        VideoSink sink = runs.videoSink();
        if (sink == null) return;
        List<MediaProbe.Subtitle> text = media.shownSubtitles();
        if (text.isEmpty()) {
            if (media.hasVideo()) LOGGER.info("Media file {} has no subtitles this mod shows.", name);
            return;
        }
        List<SubtitleChoice.Option> options = text.stream()
                .map(sub -> new SubtitleChoice.Option(subtitleKey(sub),
                        SubtitleChoice.mediaLabel(sub.language(), sub.title(), sub.forced(), kindOf(sub))))
                .toList();
        Set<String> problems = ConcurrentHashMap.newKeySet();
        Consumer<String> problem = reason -> {
            if (problems.add(reason)) {
                LOGGER.info("Media file {} has subtitles this mod skips: {}. Later ones are counted, not "
                        + "logged.", name, reason);
            }
        };
        sink.subtitleSource(new SubtitleSource() {
            @Override
            public List<SubtitleChoice.Option> options() {
                return options;
            }

            @Override
            public String autoKey(String playerLanguage) {
                return media.subtitle(playerLanguage).map(MediaFolderTrack::subtitleKey).orElse(null);
            }

            @Override
            public void extract(String key, CueSink deliver, BooleanSupplier wanted) {
                BooleanSupplier stillWanted = () -> !runs.isStopped() && wanted.getAsBoolean();
                text.stream().filter(sub -> subtitleKey(sub).equals(key)).findFirst().ifPresent(subtitle -> {
                    if (!stillWanted.getAsBoolean()) return;
                    LOGGER.info("Media file {} shows subtitle stream {} ({}, {}).", name,
                            subtitle.index(), subtitle.codec(), subtitle.language() == null
                                    || subtitle.language().isEmpty() ? "no language" : subtitle.language());
                    try {
                        new SubtitleReader(() -> new FileSource(file), subtitle.index(), ModuleRun.OTHERS, problem)
                                .run(MediaFolderTrack.this::getPosition, stillWanted, deliver);
                    } catch (IOException e) {
                        LOGGER.info("The subtitles of media file {} could not be read: {}", name,
                                e.getMessage());
                    } catch (RuntimeException e) {
                        LOGGER.warn("The subtitles of media file {} stopped: {}", name, e.toString());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
        });
    }

    // The mod's own word for a picture track; a text track needs none.
    private static String kindOf(MediaProbe.Subtitle subtitle) {
        if (!subtitle.isPicture()) return null;
        return "dvd_subtitle".equals(subtitle.codec()) ? "DVD" : "Blu-ray";
    }

    private static String subtitleKey(MediaProbe.Subtitle subtitle) {
        return "s:" + subtitle.index();
    }

    @Override
    public void setPosition(long position) {
        runs.seek(position, super::setPosition);
    }

    @Override
    public void stop() {
        runs.stop(super::stop);
    }

    @Override
    protected AudioTrack makeShallowClone() {
        return new MediaFolderTrack(trackInfo, name, sourceManager);
    }

    @Override
    public AudioSourceManager getSourceManager() {
        return sourceManager;
    }

    private final class Copies extends ModuleCopies {
        private final Path file;
        private boolean subtitlesStarted;

        Copies(Path file, ModuleMedia module) {
            super(runs, audio, module, "Media file " + name);
            this.file = file;
        }

        @Override
        CopyRun run(int soundIndex, boolean picture) {
            return sourceManager.moduleRun(file, name, soundIndex, picture);
        }

        @Override
        void pictureStarts() {
            if (subtitlesStarted) return;
            subtitlesStarted = true;
            startSubtitles(file, media());
        }

        @Override
        public boolean pictureOptional() {
            return true;
        }

        @Override
        public CopyRuns.Next ended(CopyRuns.RunEnd end) {
            return CopyRuns.Next.END;
        }
    }
}
