package com.nachtraben.soundstage.core.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;

public final class MediaNames {

    public static final int MAX_LENGTH = 200;

    private MediaNames() {}

    public static boolean isAcceptable(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_LENGTH) return false;
        if (name.charAt(0) == '.') return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || Character.isISOControl(c)) return false;
        }
        return true;
    }

    public enum Found { FILE, MISSING, UNREADABLE }

    public record Lookup(Found found, Path file) {
        public static final Lookup MISSING = new Lookup(Found.MISSING, null);
        public static final Lookup UNREADABLE = new Lookup(Found.UNREADABLE, null);
    }

    public static Optional<Path> resolve(Path root, String name) {
        Lookup lookup = lookup(root, name);
        return lookup.found() == Found.FILE ? Optional.of(lookup.file()) : Optional.empty();
    }

    // Missing and unreadable are different answers, because a player is told which.
    public static Lookup lookup(Path root, String name) {
        if (!isAcceptable(name)) return Lookup.MISSING;
        Path folder = root.toAbsolutePath().normalize();
        Path file;
        try {
            file = folder.resolve(name).normalize();
        } catch (InvalidPathException e) {
            return Lookup.MISSING;
        }
        // Checked again after resolving: a platform's parser can read an accepted name otherwise (C:clip.mp4).
        if (!folder.equals(file.getParent())) return Lookup.MISSING;
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            return Lookup.MISSING;
        } catch (IOException | RuntimeException e) {
            return Lookup.UNREADABLE;
        }
        if (!attributes.isRegularFile()) return Lookup.MISSING;
        try (InputStream ignored = Files.newInputStream(file)) {
            return new Lookup(Found.FILE, file);
        } catch (IOException | RuntimeException e) {
            return Lookup.UNREADABLE;
        }
    }
}
