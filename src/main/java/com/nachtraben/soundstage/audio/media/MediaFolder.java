package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.core.video.MediaListing;
import com.nachtraben.soundstage.core.video.MediaNames;
import dev.armadeus.armalib.core.thread.DaemonThreads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class MediaFolder {

    public static final String DIRECTORY = "soundstage-media";

    static final int SHOWN_UNREADABLE = 5;

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static volatile Path root;

    // A browse request every second would repeat one failure; it is said again only when it changes or has cleared.
    private static volatile String listFailure;
    private static volatile int longNamesTold;

    private MediaFolder() {}

    public static void serverStarting(Path serverDirectory, boolean enabled) {
        Path folder = serverDirectory.resolve(DIRECTORY).toAbsolutePath().normalize();
        root = folder;
        if (enabled) startCheck(folder);
    }

    // The folder is made at once; listing it and opening its files can be slow on a cold or shared disk, so that part
    // runs off the server thread. Returns that thread, or null when nothing is left to look at.
    static Thread startCheck(Path folder) {
        BasicFileAttributes attributes = null;
        try {
            attributes = Files.readAttributes(folder, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            if (!create(folder)) return null;
        } catch (IOException e) {
            LOGGER.warn("The media folder {} cannot be read ({}), so no media file can be played from it. "
                    + "Check that the game is allowed to read that location.", folder, reason(e));
            return null;
        }
        if (attributes != null && !attributes.isDirectory()) {
            LOGGER.warn("{} is a file, not a folder, so no media file can be played from it. A shortcut "
                    + "or alias made in a file manager counts as a file; put a real folder with this name there "
                    + "instead.", folder);
            return null;
        }
        Thread thread = DaemonThreads.create("Soundstage-media-folder-check", () -> scan(folder));
        thread.start();
        return thread;
    }

    private static boolean create(Path folder) {
        try {
            Files.createDirectories(folder);
            LOGGER.warn("The media folder did not exist, so it was created at {}. Put media files there "
                    + "to play them with media:<file name>.", folder);
            return true;
        } catch (IOException e) {
            LOGGER.warn("The media folder {} did not exist and could not be created ({}).", folder,
                    reason(e));
            return false;
        }
    }

    private static void scan(Path folder) {
        List<String> unreadable = new ArrayList<>();
        int looked = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                if (!MediaNames.isAcceptable(name)) continue;
                if (MediaNames.lookup(folder, name).found() == MediaNames.Found.UNREADABLE) unreadable.add(name);
                if (++looked >= MediaListing.MAX_ENTRIES) break;
            }
        } catch (IOException e) {
            LOGGER.warn("The media folder {} cannot be listed ({}), so no media file can be played from "
                    + "it. Check that the game is allowed to read that location.", folder, reason(e));
            return;
        }
        if (unreadable.isEmpty()) return;
        unreadable.sort(String.CASE_INSENSITIVE_ORDER);
        int shown = Math.min(unreadable.size(), SHOWN_UNREADABLE);
        LOGGER.warn("{} {} in the media folder {} cannot be read and will not play: {}{}. Check who is "
                        + "allowed to read them.", unreadable.size(), unreadable.size() == 1 ? "file" : "files",
                folder, String.join(", ", unreadable.subList(0, shown)),
                unreadable.size() > shown ? " and " + (unreadable.size() - shown) + " more" : "");
    }

    // The system's own words where it gave some (macOS says "Operation not permitted" for a protected place).
    static String reason(IOException e) {
        if (e instanceof AccessDeniedException) return "Permission denied";
        if (e instanceof NoSuchFileException) return "No such file or folder";
        if (e instanceof NotDirectoryException) return "Not a folder";
        if (e instanceof FileSystemException failure && failure.getReason() != null) return failure.getReason();
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    public static Path folder() {
        return root;
    }

    public static void serverStopped() {
        root = null;
    }

    public static Optional<Path> resolve(String name) {
        Path folder = root;
        return folder == null ? Optional.empty() : MediaNames.resolve(folder, name);
    }

    public static MediaNames.Lookup lookup(String name) {
        Path folder = root;
        return folder == null ? MediaNames.Lookup.MISSING : MediaNames.lookup(folder, name);
    }

    public static MediaListing.Result listNames() {
        Path folder = root;
        if (folder == null) return new MediaListing.Result(List.of(), false);
        List<String> names = new ArrayList<>();
        int tooLong = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();
                if (MediaNames.isAcceptable(name) && Files.isRegularFile(entry)) {
                    names.add(name);
                } else if (name.length() > MediaNames.MAX_LENGTH) {
                    tooLong++;
                }
            }
        } catch (IOException e) {
            String failure = folder + ": " + reason(e);
            if (!failure.equals(listFailure)) {
                listFailure = failure;
                LOGGER.warn("The media folder {} cannot be listed ({}).", folder, reason(e));
            }
            return MediaListing.Result.cannotRead();
        }
        listFailure = null;
        if (tooLong != longNamesTold) {
            longNamesTold = tooLong;
            if (tooLong > 0) {
                LOGGER.warn("{} files in the media folder have names longer than {} characters; they are "
                        + "not listed and cannot be played until renamed.", tooLong, MediaNames.MAX_LENGTH);
            }
        }
        return MediaListing.cap(names, MediaListing.MAX_ENTRIES);
    }
}
