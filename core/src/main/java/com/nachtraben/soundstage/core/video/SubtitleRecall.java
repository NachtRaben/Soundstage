package com.nachtraben.soundstage.core.video;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

// A player's own subtitle choice for a film, kept by their game for the session, so a Stop or a replay of the same
// film, which starts the server's side afresh on Auto, gets it back without the player choosing again.
public final class SubtitleRecall {
    // Longer than the server's own wait between one player's subtitle choices, so asking again never queues behind
    // the last ask.
    public static final long ASK_AGAIN_NANOS = 1_000_000_000L;
    private static final int ASKED_CAPACITY = 64;

    private final SubtitleChoice.Memory memory = new SubtitleChoice.Memory();
    private final Map<String, Long> asked = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > ASKED_CAPACITY;
        }
    };

    // The server names a track by this digest of its identifier, which says nothing of where the film is.
    public static String trackKey(String identifier) {
        if (identifier == null || identifier.isEmpty()) return "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identifier.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // The player chose; Auto forgets the track, as it is where every film starts.
    public synchronized void chosen(String track, String choice) {
        if (track == null || track.isEmpty()) return;
        memory.put(track, choice);
    }

    public synchronized String remembered(String track) {
        return track == null || track.isEmpty() ? SubtitleChoice.AUTO : memory.get(track);
    }

    // What to ask the server for, now that it offers this track at a receiver with `current` chosen; null for nothing.
    // A track no longer offered, or a choice in force, asks for nothing; each is asked at most once a second.
    public synchronized String recall(String receiver, String track, String current, Collection<String> offered,
                                      long nowNanos) {
        if (track == null || track.isEmpty()) return null;
        String wanted = memory.get(track);
        if (SubtitleChoice.AUTO.equals(wanted) || wanted.equals(current)) return null;
        if (!SubtitleChoice.OFF.equals(wanted) && !offered.contains(wanted)) return null;
        String at = receiver + '|' + track;
        Long last = asked.get(at);
        if (last != null && nowNanos - last < ASK_AGAIN_NANOS) return null;
        asked.put(at, nowNanos);
        return wanted;
    }
}
