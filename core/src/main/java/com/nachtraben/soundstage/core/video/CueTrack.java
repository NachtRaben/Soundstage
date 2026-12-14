package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record CueTrack(List<SubtitleCue> cues) {

    public static final CueTrack EMPTY = new CueTrack(List.of());

    // In the order they start, which is how a viewer's cursor walks them.
    public CueTrack {
        cues = List.copyOf(cues);
        for (int i = 1; i < cues.size(); i++) {
            if (cues.get(i).startMs() < cues.get(i - 1).startMs()) {
                List<SubtitleCue> sorted = new ArrayList<>(cues);
                sorted.sort(Comparator.comparingLong(SubtitleCue::startMs));
                cues = List.copyOf(sorted);
                break;
            }
        }
    }
}
