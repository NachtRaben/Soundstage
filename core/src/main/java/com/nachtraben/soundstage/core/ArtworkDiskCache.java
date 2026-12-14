package com.nachtraben.soundstage.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.function.LongSupplier;

public final class ArtworkDiskCache {

    public static final long DEFAULT_MAX_BYTES = 256L * 1024 * 1024;

    public static final String PART_SUFFIX = ".part";

    static final String SMALL_SUFFIX = ".s.png";
    static final String LARGE_SUFFIX = ".l.png";
    static final String META_SUFFIX = ".m.txt";

    public record Meta(long checkedAt, String etag, String lastModified) {}

    private final Path folder;
    private final long maxBytes;
    private final LongSupplier clockMillis;

    public ArtworkDiskCache(Path folder, long maxBytes) {
        this(folder, maxBytes, System::currentTimeMillis);
    }

    public ArtworkDiskCache(Path folder, long maxBytes, LongSupplier clockMillis) {
        this.folder = folder.toAbsolutePath().normalize();
        this.maxBytes = Math.max(0, maxBytes);
        this.clockMillis = clockMillis;
    }

    public synchronized int start() {
        int removed = 0;
        if (!Files.isDirectory(folder)) return removed;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path file : stream) {
                String name = file.getFileName().toString();
                boolean part = name.endsWith(PART_SUFFIX);
                boolean orphan = !part && !isEntryName(name);
                if ((part || orphan) && deleteQuietly(file)) removed++;
            }
        } catch (IOException ignored) {
        }
        for (String token : tokens()) {
            Path small = folder.resolve(token + SMALL_SUFFIX), large = folder.resolve(token + LARGE_SUFFIX);
            if (Files.isRegularFile(small) != Files.isRegularFile(large)) {
                deleteQuietly(small);
                deleteQuietly(large);
                deleteQuietly(folder.resolve(token + META_SUFFIX));
                removed++;
            }
        }
        evict();
        return removed;
    }

    public synchronized RelayedArtwork.Sizes load(String token) {
        if (!RelayedArtwork.isToken(token)) return null;
        Path small = folder.resolve(token + SMALL_SUFFIX), large = folder.resolve(token + LARGE_SUFFIX);
        try {
            if (!Files.isRegularFile(small) || !Files.isRegularFile(large)) return null;
            byte[] smallBytes = Files.readAllBytes(small), largeBytes = Files.readAllBytes(large);
            if (smallBytes.length == 0 || largeBytes.length == 0) return null;
            touch(small);
            touch(large);
            Path meta = folder.resolve(token + META_SUFFIX);
            if (Files.isRegularFile(meta)) touch(meta);
            return new RelayedArtwork.Sizes(smallBytes, largeBytes);
        } catch (IOException e) {
            return null;
        }
    }

    public synchronized boolean store(String token, RelayedArtwork.Sizes sizes) {
        if (!RelayedArtwork.isToken(token) || sizes == null || sizes.small().length == 0
                || sizes.large().length == 0 || sizes.bytes() > maxBytes) {
            return false;
        }
        try {
            Files.createDirectories(folder);
            put(folder.resolve(token + SMALL_SUFFIX), sizes.small());
            put(folder.resolve(token + LARGE_SUFFIX), sizes.large());
        } catch (IOException e) {
            deleteQuietly(folder.resolve(token + SMALL_SUFFIX));
            deleteQuietly(folder.resolve(token + LARGE_SUFFIX));
            return false;
        }
        evict();
        return true;
    }

    public synchronized Meta meta(String token) {
        if (!RelayedArtwork.isToken(token)) return null;
        try {
            List<String> lines = Files.readAllLines(folder.resolve(token + META_SUFFIX));
            if (lines.isEmpty()) return null;
            long checked = Long.parseLong(lines.get(0).strip());
            String etag = lines.size() > 1 && !lines.get(1).isEmpty() ? lines.get(1) : null;
            String modified = lines.size() > 2 && !lines.get(2).isEmpty() ? lines.get(2) : null;
            return new Meta(checked, etag, modified);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public synchronized boolean storeMeta(String token, Meta meta) {
        if (!RelayedArtwork.isToken(token) || meta == null) return false;
        try {
            Files.createDirectories(folder);
            String text = meta.checkedAt() + "\n" + oneLine(meta.etag()) + "\n" + oneLine(meta.lastModified()) + "\n";
            put(folder.resolve(token + META_SUFFIX), text.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String oneLine(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ');
    }

    public synchronized long bytes() {
        long total = 0;
        for (Path file : files()) total += sizeOf(file);
        return total;
    }

    // By picture, not by file: its two sizes and its validators go together, the least lately used first.
    public synchronized int evict() {
        final class Kept {
            final List<Path> files = new ArrayList<>();
            long size;
            long used = Long.MIN_VALUE;
        }
        Map<String, Kept> byToken = new HashMap<>();
        long total = 0;
        for (Path file : files()) {
            long size = sizeOf(file);
            total += size;
            String name = file.getFileName().toString();
            int dot = name.indexOf('.');
            Kept entry = byToken.computeIfAbsent(dot < 0 ? name : name.substring(0, dot), token -> new Kept());
            entry.files.add(file);
            entry.size += size;
            entry.used = Math.max(entry.used, usedAt(file));
        }
        List<Kept> kept = new ArrayList<>(byToken.values());
        kept.sort(Comparator.comparingLong(entry -> entry.used));
        int removed = 0;
        for (Kept entry : kept) {
            if (total <= maxBytes) break;
            for (Path file : entry.files) {
                if (deleteQuietly(file)) removed++;
            }
            total -= entry.size;
        }
        return removed;
    }

    private void put(Path target, byte[] bytes) throws IOException {
        Path part = target.resolveSibling(target.getFileName() + PART_SUFFIX);
        Files.write(part, bytes);
        try {
            Files.move(part, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        }
        touch(target);
    }

    private static boolean isEntryName(String name) {
        int length = RelayedArtwork.TOKEN_LENGTH;
        return (name.endsWith(SMALL_SUFFIX) || name.endsWith(LARGE_SUFFIX) || name.endsWith(META_SUFFIX))
                && RelayedArtwork.isToken(name.substring(0, Math.min(length, name.length())))
                && name.length() == length + SMALL_SUFFIX.length();
    }

    private List<String> tokens() {
        List<String> tokens = new ArrayList<>();
        for (Path file : files()) {
            String name = file.getFileName().toString();
            String token = name.substring(0, RelayedArtwork.TOKEN_LENGTH);
            if (name.endsWith(SMALL_SUFFIX) && !tokens.contains(token)) tokens.add(token);
            if (name.endsWith(LARGE_SUFFIX) && !tokens.contains(token)) tokens.add(token);
        }
        return tokens;
    }

    private List<Path> files() {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(folder)) return files;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path file : stream) {
                if (isEntryName(file.getFileName().toString()) && Files.isRegularFile(file)) files.add(file);
            }
        } catch (IOException ignored) {
        }
        return files;
    }

    private static long sizeOf(Path file) {
        try {
            return Files.readAttributes(file, BasicFileAttributes.class).size();
        } catch (IOException e) {
            return 0;
        }
    }

    private static long usedAt(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    private void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.fromMillis(clockMillis.getAsLong()));
        } catch (IOException ignored) {
        }
    }

    private static boolean deleteQuietly(Path file) {
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            return false;
        }
    }
}
