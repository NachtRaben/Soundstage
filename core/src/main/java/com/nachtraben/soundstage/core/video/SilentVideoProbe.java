package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.container.MediaContainerDescriptor;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerDetectionResult;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerHints;
import com.sedmelluq.discord.lavaplayer.container.MediaContainerProbe;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.tools.Units;
import com.sedmelluq.discord.lavaplayer.tools.io.SeekableInputStream;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Set;

public final class SilentVideoProbe implements MediaContainerProbe {

    public static final String THROUGH_RUNS = "module";

    public static final Set<String> CONTAINERS = Set.of("mp4", "matroska/webm");

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static final int[] EBML_MAGIC = {0x1A, 0x45, 0xDF, 0xA3};

    private static final int[] MP4_MAGIC = {-1, -1, -1, -1, 'f', 't', 'y', 'p'};

    private final MediaContainerProbe inner;

    public SilentVideoProbe(MediaContainerProbe inner) {
        this.inner = inner;
    }

    @Override
    public String getName() {
        return inner.getName();
    }

    @Override
    public boolean matchesHints(MediaContainerHints hints) {
        return inner.matchesHints(hints);
    }

    @Override
    public MediaContainerDetectionResult probe(AudioReference reference, SeekableInputStream inputStream)
            throws IOException {
        long start = inputStream.getPosition();
        MediaContainerDetectionResult result;
        try {
            result = inner.probe(reference, inputStream);
        } catch (RuntimeException e) {
            if (causedByIo(e) || !startsWithMagic(inputStream, start)) throw e;
            LOGGER.debug("The {} reader could not read {}; trying the media module",
                    inner.getName(), reference.identifier, e);
            return moduleResult(reference);
        }
        if (result == null || !result.isContainerDetected() || result.isSupportedFile() || result.isReference()) {
            return result;
        }
        return moduleResult(reference);
    }

    private MediaContainerDetectionResult moduleResult(AudioReference reference) {
        AudioTrackInfo info = new AudioTrackInfo(titleOf(reference.identifier, "Unknown title"),
                "Unknown artist", Units.DURATION_MS_UNKNOWN, reference.identifier, false, reference.identifier,
                null, null);
        return MediaContainerDetectionResult.supportedFormat(this, THROUGH_RUNS, info);
    }

    private boolean startsWithMagic(SeekableInputStream inputStream, long start) throws IOException {
        int[] magic = "mp4".equals(inner.getName()) ? MP4_MAGIC
                : "matroska/webm".equals(inner.getName()) ? EBML_MAGIC : null;
        if (magic == null) return false;
        inputStream.seek(start);
        try {
            for (int expected : magic) {
                int read = inputStream.read();
                if (read < 0 || (expected != -1 && read != expected)) return false;
            }
            return true;
        } finally {
            inputStream.seek(start);
        }
    }

    private static boolean causedByIo(Throwable failure) {
        for (Throwable at = failure; at != null; at = at.getCause() == at ? null : at.getCause()) {
            if (at instanceof IOException) return true;
        }
        return false;
    }

    @Override
    public AudioTrack createTrack(String parameters, AudioTrackInfo trackInfo, SeekableInputStream inputStream) {
        if (THROUGH_RUNS.equals(parameters)) {
            LOGGER.warn("A video's sound was handed to LavaPlayer's own "
                    + "reader, which cannot read it; it plays only through the media module.");
            throw new FriendlyException("This server can't play that video's sound.",
                    FriendlyException.Severity.COMMON, null);
        }
        return inner.createTrack(parameters, trackInfo, inputStream);
    }

    public static boolean throughRuns(MediaContainerDescriptor descriptor) {
        return descriptor != null && descriptor.probe instanceof SilentVideoProbe
                && THROUGH_RUNS.equals(descriptor.parameters);
    }

    static String titleOf(String identifier, String fallback) {
        try {
            String path = new URI(identifier).getRawPath();
            if (path == null) return fallback;
            String name = path.substring(path.lastIndexOf('/') + 1);
            name = URLDecoder.decode(name, StandardCharsets.UTF_8);
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            return name.isBlank() ? fallback : name;
        } catch (Exception e) {
            return fallback;
        }
    }
}
