package com.nachtraben.soundstage.audio.media;

import dev.armadeus.armalib.media.ArmaMedia;
import dev.armadeus.armaweave.media.ffmpeg.FfmpegPack;
import dev.armadeus.armaweave.media.settings.Consent;
import dev.armadeus.armaweave.media.settings.MediaSettings;
import dev.armadeus.armaweave.media.settings.PackState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

// FFmpeg as Soundstage itself once downloaded it becomes the media module's codec pack, with the agreement
// carried over, so nobody downloads it or is asked again. Tried once per folder; the marker file keeps the result.
public final class DownloadCarryOver {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    static final String FOLDER = "soundstage-natives";
    static final String SOURCE = "Soundstage's download";
    static final String MARKER = "carried-over.txt";
    private static final String JAR_GLOB = "ffmpeg-8.1.2-1.5.14-*.jar";
    private static final AtomicBoolean STARTED = new AtomicBoolean();

    private DownloadCarryOver() {
    }

    // Off the server thread: the decoders start first, and the jar's files are checked by their hashes.
    public static void serverStarting(Path game) {
        if (game == null || !STARTED.compareAndSet(false, true)) return;
        Path folder = game.resolve(FOLDER);
        Path jar = earlierDownload(folder);
        if (jar == null || Files.exists(folder.resolve(MARKER))) return;
        ArmaMedia.host().ready()
                .thenCompose(settings -> carryOver(settings, folder, jar))
                .whenComplete((state, failure) -> finished(folder, state, failure));
    }

    // The jar of an earlier download in the folder, or null when there is none.
    static Path earlierDownload(Path folder) {
        if (!Files.isDirectory(folder)) return null;
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(folder, JAR_GLOB)) {
            for (Path jar : jars) {
                if (Files.isRegularFile(jar)) return jar;
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    // Null when nothing is carried: the pack is already installed here, or its terms were already agreed to.
    static CompletableFuture<PackState> carryOver(MediaSettings settings, Path folder, Path jar) {
        if (settings.state(FfmpegPack.ID).code() == PackState.Code.READY || settings.consent(FfmpegPack.ID) != null) {
            return CompletableFuture.completedFuture(null);
        }
        Instant when;
        try {
            when = Files.getLastModifiedTime(jar).toInstant();
        } catch (IOException e) {
            when = Instant.EPOCH;
        }
        Consent consent = Consent.carriedOver(SOURCE, when, FfmpegPack.ID,
                settings.pack(FfmpegPack.ID).termsVersion());
        return settings.adopt(FfmpegPack.ID, List.of(folder), consent);
    }

    // The line the log and the marker keep, or null when nothing was carried.
    static String outcome(Path folder, PackState state, Throwable failure) {
        if (failure != null) {
            return "Soundstage's earlier FFmpeg download in " + folder + " was not carried over: " + reason(failure)
                    + ". An operator can download the codec pack from the Video and audio decoders page.";
        }
        if (state == null) return null;
        if (state.code() == PackState.Code.READY) {
            return "Soundstage's earlier FFmpeg download in " + folder + " is now the media module's codec pack, "
                    + "with its agreement carried over; that folder is no longer used and may be removed.";
        }
        return "Soundstage's earlier FFmpeg download in " + folder + " was not carried over: " + state.reason()
                + ". An operator can download the codec pack from the Video and audio decoders page.";
    }

    // A failure from a later stage comes wrapped; the log says what went wrong, not the wrapping.
    private static String reason(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;
        String message = cause.getMessage();
        return message == null || message.isBlank() ? "it stopped without saying why" : message;
    }

    private static void finished(Path folder, PackState state, Throwable failure) {
        String line = outcome(folder, state, failure);
        if (line == null) return;
        if (state != null && state.code() == PackState.Code.READY) LOGGER.info(line);
        else LOGGER.warn(line);
        try {
            Files.writeString(folder.resolve(MARKER), line + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Soundstage could not note the carried-over download in {}: {}", folder, e.toString());
        }
    }
}
