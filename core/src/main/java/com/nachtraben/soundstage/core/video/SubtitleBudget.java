package com.nachtraben.soundstage.core.video;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

// What the server's subtitle extractions hold in all and how many run; every start and every reader's growth asks it.
public final class SubtitleBudget {

    // Cues, pictures, file blocks and sample tables together.
    public static final long SERVER_BYTES = 256L * 1024 * 1024;
    // What a reader holds before its first cue: the engine keeps up to 16 MiB of file blocks, then the sample tables.
    public static final long READER_BYTES = 20L * 1024 * 1024;
    // One viewer's own extractions across every film; one others share counts for nobody.
    public static final int VIEWER_READERS = 4;

    private static final int CUE_OVERHEAD = 48;
    private static final int REVEAL_BYTES = 24;

    private final long limit;
    private final long startBytes;
    private final int readers;
    private final int perViewer;
    private final AtomicLong held = new AtomicLong();
    private final Map<Object, Integer> byViewer = new HashMap<>();
    private int running;

    public SubtitleBudget(long limit) {
        this(limit, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public SubtitleBudget(long limit, long startBytes, int readers, int perViewer) {
        this.limit = limit;
        this.startBytes = startBytes;
        this.readers = readers;
        this.perViewer = perViewer;
    }

    // A start takes one of the server's readers and room for startBytes; viewer is null for one others share.
    public synchronized boolean claim(Object viewer) {
        if (running >= readers || held.get() + startBytes >= limit) return false;
        if (viewer != null && byViewer.getOrDefault(viewer, 0) >= perViewer) return false;
        running++;
        if (viewer != null) byViewer.merge(viewer, 1, Integer::sum);
        return true;
    }

    public synchronized void release(Object viewer) {
        running--;
        if (viewer != null) byViewer.computeIfPresent(viewer, (unused, n) -> n > 1 ? n - 1 : null);
    }

    public synchronized int running() {
        return running;
    }

    public long startBytes() {
        return startBytes;
    }

    public void add(long delta) {
        held.addAndGet(delta);
    }

    public boolean full() {
        return held.get() >= limit;
    }

    public long held() {
        return held.get();
    }

    public long limit() {
        return limit;
    }

    public static long bytesOf(CueTrack track) {
        long bytes = 0;
        for (SubtitleCue cue : track.cues()) bytes += bytesOf(cue);
        return bytes;
    }

    public static long bytesOf(SubtitleCue cue) {
        return CUE_OVERHEAD + 2L * cue.text().length() + (long) REVEAL_BYTES * cue.reveals().size()
                + (cue.picture() == null ? 0 : cue.picture().bytes());
    }
}
