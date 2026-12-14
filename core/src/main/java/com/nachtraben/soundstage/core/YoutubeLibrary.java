package com.nachtraben.soundstage.core;

import dev.lavalink.youtube.YoutubeAudioSourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

// Which copy of ArmaLib's YouTube part runs. Another mod may nest a newer one, and the loader then picks it over ours.
public record YoutubeLibrary(String version, String youtubeSource, String build) {

    public static final String VERSION = "Implementation-Version";
    public static final String YOUTUBE_SOURCE = "YouTube-Source-Version";
    public static final String BUILD = "ArmaLib-Build";

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    private static final String BUILT_WITH = "/soundstage/armalib.properties";

    public enum Origin { OWN, NEWER, OLDER, UNKNOWN }

    // Read once: the copy a game loaded cannot change while it runs.
    private static final class Running {
        static final YoutubeLibrary LIBRARY = of(manifest(YoutubeAudioSourceManager.class));
        static final String BUILT_WITH = builtWithResource();
    }

    public static YoutubeLibrary running() {
        return Running.LIBRARY;
    }

    // The ArmaLib version this Soundstage was built with and nests.
    public static String builtWith() {
        return Running.BUILT_WITH;
    }

    public static void log() {
        YoutubeLibrary library = running();
        String line = "YouTube support: " + library.describe(builtWith());
        if (library.origin(builtWith()) == Origin.OLDER) LOGGER.warn(line);
        else LOGGER.info(line);
    }

    public static YoutubeLibrary of(Manifest manifest) {
        if (manifest == null) return new YoutubeLibrary(null, null, null);
        Attributes main = manifest.getMainAttributes();
        return new YoutubeLibrary(value(main, VERSION), value(main, YOUTUBE_SOURCE), value(main, BUILD));
    }

    // The manifest beside a class's own file, through the scheme its loader gave that file, or null from a folder.
    static Manifest manifest(Class<?> type) {
        String file = type.getName().replace('.', '/') + ".class";
        URL classFile = type.getResource("/" + file);
        if (classFile == null) return null;
        String at = classFile.toString();
        if (!at.endsWith(file)) return null;
        try {
            URLConnection connection = new URL(classFile, at.substring(0, at.length() - file.length())
                    + JarFile.MANIFEST_NAME).openConnection();
            connection.setUseCaches(false);
            try (InputStream in = connection.getInputStream()) {
                return new Manifest(in);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public Origin origin(String builtWith) {
        if (version == null || builtWith == null) return Origin.UNKNOWN;
        int order = compareVersions(version, builtWith);
        return order == 0 ? Origin.OWN : order > 0 ? Origin.NEWER : Origin.OLDER;
    }

    public String text() {
        if (version == null) {
            return build == null ? "ArmaLib YouTube, version unknown" : "ArmaLib YouTube, build " + build;
        }
        if (youtubeSource == null) return "ArmaLib YouTube " + version;
        return "ArmaLib YouTube " + version + " (youtube-source " + youtubeSource + ")";
    }

    public String describe(String builtWith) {
        return switch (origin(builtWith)) {
            case OWN -> text() + ", Soundstage's own copy";
            case NEWER -> text() + ", a newer copy from another mod, such as the Soundstage YouTube Update";
            case OLDER -> text() + ", an older copy from another mod, used in place of Soundstage's own " + builtWith;
            case UNKNOWN -> text();
        };
    }

    // Numbers compare as numbers, and a release ranks above its own pre-releases; build metadata after + is ignored.
    static int compareVersions(String a, String b) {
        String left = withoutBuild(a);
        String right = withoutBuild(b);
        int leftDash = left.indexOf('-');
        int rightDash = right.indexOf('-');
        String[] leftParts = (leftDash < 0 ? left : left.substring(0, leftDash)).split("\\.");
        String[] rightParts = (rightDash < 0 ? right : right.substring(0, rightDash)).split("\\.");
        for (int i = 0; i < Math.max(leftParts.length, rightParts.length); i++) {
            int order = comparePart(i < leftParts.length ? leftParts[i] : "0",
                    i < rightParts.length ? rightParts[i] : "0");
            if (order != 0) return order;
        }
        if (leftDash < 0 || rightDash < 0) return Boolean.compare(leftDash < 0, rightDash < 0);
        return left.substring(leftDash + 1).compareTo(right.substring(rightDash + 1));
    }

    private static int comparePart(String a, String b) {
        if (number(a) && number(b)) return Integer.compare(Integer.parseInt(a), Integer.parseInt(b));
        return a.compareTo(b);
    }

    private static boolean number(String part) {
        return !part.isEmpty() && part.length() < 10 && part.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static String withoutBuild(String version) {
        int plus = version.indexOf('+');
        return plus < 0 ? version : version.substring(0, plus);
    }

    private static String value(Attributes attributes, String name) {
        String value = attributes.getValue(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String builtWithResource() {
        try (InputStream in = YoutubeLibrary.class.getResourceAsStream(BUILT_WITH)) {
            if (in == null) return null;
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version");
            return version == null || version.isBlank() || version.contains("$") ? null : version.trim();
        } catch (IOException e) {
            return null;
        }
    }
}
