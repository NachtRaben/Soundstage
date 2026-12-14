package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.List;

public final class ReceiverCues {

    public static final int MAX_HELD_CUES = 500;
    // A receiver's own entry, so receivers holding nothing still count.
    static final long RECEIVER_BYTES = 256;

    private int generation = Integer.MIN_VALUE;
    private final List<SubtitleCue> cues = new ArrayList<>();
    private long bytes;

    public void apply(int packetGeneration, boolean reset, List<SubtitleCue> incoming) {
        if (packetGeneration != generation) {
            generation = packetGeneration;
            cues.clear();
            bytes = 0;
        } else if (reset) {
            cues.clear();
            bytes = 0;
        }
        for (SubtitleCue cue : incoming) {
            if (cues.size() >= MAX_HELD_CUES) bytes -= SubtitleBudget.bytesOf(cues.remove(0));
            cues.add(cue);
            bytes += SubtitleBudget.bytesOf(cue);
        }
    }

    public long bytes() {
        return RECEIVER_BYTES + bytes;
    }

    public int generation() {
        return generation;
    }

    public String activeText(long trackMillis) {
        SubtitleCue active = active(trackMillis);
        return active == null ? null : active.visibleText(trackMillis);
    }

    // The cue due at the track's time, the latest to start where several overlap, or null.
    public SubtitleCue active(long trackMillis) {
        SubtitleCue active = null;
        for (SubtitleCue cue : cues) {
            if (cue.containsMillis(trackMillis) && (active == null || cue.startMs() >= active.startMs())) {
                active = cue;
            }
        }
        return active;
    }

    public int size() {
        return cues.size();
    }
}
