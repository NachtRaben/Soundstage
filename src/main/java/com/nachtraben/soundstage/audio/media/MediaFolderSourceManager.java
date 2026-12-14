package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.config.SoundstageConfig;
import com.nachtraben.soundstage.core.LoadFailureMessage;
import com.nachtraben.soundstage.core.video.MediaNames;
import com.nachtraben.soundstage.core.video.FileSource;
import com.nachtraben.soundstage.core.video.MediaProbe;
import com.nachtraben.soundstage.core.video.ModuleMedia;
import com.nachtraben.soundstage.core.video.backend.CopyPlanner;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.source.AudioSourceManager;
import com.sedmelluq.discord.lavaplayer.source.local.LocalAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import com.sedmelluq.discord.lavaplayer.track.InternalAudioTrack;
import dev.armadeus.armaweave.media.container.TsDemuxer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.file.Path;

import static com.sedmelluq.discord.lavaplayer.tools.FriendlyException.Severity.COMMON;

public final class MediaFolderSourceManager implements AudioSourceManager {

    public static final String PREFIX = "media:";

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final String SOURCE_NAME = "soundstage-media";
    private static final int ENCODING_VERSION = 1;
    public static final String AUTHOR = "Media folder";
    static final String UNREADABLE_FILE = "The server can't read that file.";

    static final long MIN_SILENT_MILLIS = 1_000;

    private final LocalAudioSourceManager soundOnly = new LocalAudioSourceManager();
    private final CopyPlanner planner;

    public MediaFolderSourceManager() {
        this(ServerEncoders.PLANNER);
    }

    MediaFolderSourceManager(CopyPlanner planner) {
        this.planner = planner;
    }

    // How this source's films plan their copies: the server's encoders, or a test's own.
    CopyPlanner planner() {
        return planner;
    }

    // Null when the module's own demuxers do not read the file's container; IOException when they do but can't.
    ModuleMedia module(Path file) throws IOException {
        try (FileSource source = new FileSource(file)) {
            return ModuleMedia.read(source);
        }
    }

    // A container only FFmpeg's reader opens, or MPEG-TS and WAVE read in Java; null when nothing here reads it.
    ModuleMedia other(Path file) throws IOException {
        try (FileSource source = new FileSource(file)) {
            return ModuleMedia.readOther(source, ModuleRun.OTHERS);
        }
    }

    // A file the module's own demuxers do not read that LavaPlayer plays as a sound file. LavaPlayer takes an MPEG-TS
    // film for one when its sound comes first, so that is left to the module, which reads its picture.
    InternalAudioTrack soundFileFor(Path file, ModuleMedia module) throws IOException {
        if (module != null) return null;
        try (FileSource source = new FileSource(file)) {
            if (TsDemuxer.looksLikeTs(source.read(0, TsDemuxer.PROBE_BYTES))) return null;
        }
        return soundFile(file);
    }

    ModuleRun moduleRun(Path file, String name, int soundIndex, boolean picture) {
        return new ModuleRun(() -> new FileSource(file), soundIndex, picture, "media file " + name);
    }

    @Override
    public String getSourceName() {
        return SOURCE_NAME;
    }

    @Override
    public AudioItem loadItem(AudioPlayerManager manager, AudioReference reference) {
        String identifier = reference.identifier;
        if (identifier == null || !identifier.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return null;
        }
        if (!SoundstageConfig.get().enableMediaFolder()) {
            throw new FriendlyException("Media files are turned off on this server.", COMMON, null);
        }
        String name = identifier.substring(PREFIX.length()).strip();
        if (!MediaNames.isAcceptable(name)) {
            throw new FriendlyException("Name a media file by its file name alone, like media:clip.mp4.",
                    COMMON, null);
        }
        MediaNames.Lookup lookup = MediaFolder.lookup(name);
        if (lookup.found() == MediaNames.Found.UNREADABLE) {
            throw new FriendlyException(UNREADABLE_FILE, COMMON, null);
        }
        if (lookup.found() == MediaNames.Found.MISSING) {
            throw new FriendlyException("There is no file by that name in the media folder.", COMMON, null);
        }
        Path file = lookup.file();
        MediaProbe probe;
        try {
            ModuleMedia module = module(file);
            InternalAudioTrack soundFile = soundFileFor(file, module);
            if (soundFile != null) return new MediaFolderTrack(info(name, soundFile.getDuration()), name, this);
            if (module == null) module = other(file);
            probe = module == null ? null : module.probe();
        } catch (IOException e) {
            LOGGER.warn("Media file {} could not be read: {}", name, e.getMessage());
            probe = null;
        }
        if (probe != null) {
            if (!probe.hasAudio() && !probe.hasVideo()) {
                throw new FriendlyException("That media file has no sound or picture to play.", COMMON, null);
            }
            // A picture with no sound plays on silence to its last picture, whether or not its file states a length.
            if (!probe.hasAudio() && probe.durationMillis() != MediaProbe.UNKNOWN_DURATION
                    && probe.durationMillis() < MIN_SILENT_MILLIS) {
                throw new FriendlyException("That media file has no sound to play.", COMMON, null);
            }
            return new MediaFolderTrack(info(name, probe.durationMillis()), name, this);
        }
        AudioTrack readable = readSoundOnly(file, name);
        return new MediaFolderTrack(info(name, readable.getDuration()), name, this);
    }

    // A sound file LavaPlayer reads itself (MP3, FLAC, WAV, Ogg, AAC), or null for anything else.
    InternalAudioTrack soundFile(Path file) {
        try {
            AudioItem item = soundOnly.loadItem(null, new AudioReference(file.toString(), null));
            return item instanceof InternalAudioTrack track ? track : null;
        } catch (FriendlyException e) {
            return null;
        }
    }

    InternalAudioTrack readSoundOnly(Path file, String name) {
        AudioItem item;
        try {
            item = soundOnly.loadItem(null, new AudioReference(file.toString(), null));
        } catch (FriendlyException e) {
            LOGGER.warn("Nothing on this server reads media file {}: {}. {}", name, e.getMessage(),
                    LoadFailureMessage.UNPLAYABLE_TYPE_HINT);
            throw new FriendlyException(LoadFailureMessage.UNPLAYABLE_TYPE, COMMON, e);
        }
        if (item instanceof InternalAudioTrack track) {
            return track;
        }
        LOGGER.warn("Nothing on this server reads media file {}. {}", name, LoadFailureMessage.UNPLAYABLE_TYPE_HINT);
        throw new FriendlyException(LoadFailureMessage.UNPLAYABLE_TYPE, COMMON, null);
    }

    private static AudioTrackInfo info(String name, long lengthMillis) {
        String identifier = PREFIX + name;
        int dot = name.lastIndexOf('.');
        String title = dot > 0 ? name.substring(0, dot) : name;
        return new AudioTrackInfo(title, AUTHOR, lengthMillis, identifier, false, identifier, null, null);
    }

    @Override
    public boolean isTrackEncodable(AudioTrack track) {
        return track instanceof MediaFolderTrack;
    }

    @Override
    public void encodeTrack(AudioTrack track, DataOutput output) throws IOException {
        output.writeByte(ENCODING_VERSION);
        output.writeUTF(((MediaFolderTrack) track).name());
    }

    @Override
    public AudioTrack decodeTrack(AudioTrackInfo trackInfo, DataInput input) throws IOException {
        if (input.readUnsignedByte() != ENCODING_VERSION) return null;
        String name = input.readUTF();
        if (!SoundstageConfig.get().enableMediaFolder()) return null;
        return MediaNames.isAcceptable(name) ? new MediaFolderTrack(trackInfo, name, this) : null;
    }

    @Override
    public void shutdown() {
        soundOnly.shutdown();
    }
}
