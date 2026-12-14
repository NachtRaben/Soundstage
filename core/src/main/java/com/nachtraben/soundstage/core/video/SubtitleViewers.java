package com.nachtraben.soundstage.core.video;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

// Each viewer's own subtitles: what they chose, in which language Auto reads, and how far their cues have been sent.
public final class SubtitleViewers<V> {

    public record Step(boolean reset, List<SubtitleCue> due) {
        static final Step NOTHING = new Step(false, List.of());
    }

    // What a viewer may be sent of a picture cue now: it is sent, it waits for a later step, or it is passed over
    // unsent.
    public enum Take { SEND, WAIT, SKIP }

    private static final class Viewer {
        String track;
        String choice = SubtitleChoice.AUTO;
        String language;
        boolean languageKnown;
        String key;
        String autoKey;
        int generation = Integer.MIN_VALUE;
        int shareId = FRESH;
        Object lastOptions;
        // The cues sent since the receiver's last reset, oldest first, as the client holds them, and their keys: a cue
        // read late, behind others already sent, is still sent once.
        SubtitleCue[] heldCues;
        final Set<Long> sent = new HashSet<>();
        int held;
        int oldest;

        void forget() {
            if (heldCues != null) Arrays.fill(heldCues, null);
            sent.clear();
            held = 0;
            oldest = 0;
        }

        // The client drops its oldest cue to make room, so a cue is sent only when that one has ended.
        boolean mayHold(long millis) {
            return held < ReceiverCues.MAX_HELD_CUES || heldCues[oldest].endMs() <= millis;
        }

        void hold(SubtitleCue cue, long key) {
            if (heldCues == null) heldCues = new SubtitleCue[ReceiverCues.MAX_HELD_CUES];
            if (held < heldCues.length) {
                heldCues[held++] = cue;
            } else {
                sent.remove(heldCues[oldest].key());
                heldCues[oldest] = cue;
                oldest = (oldest + 1) % heldCues.length;
            }
            sent.add(key);
        }
    }

    // One step's cues fit one packet; the rest wait for the next heartbeat.
    public static final int MAX_CUES_PER_STEP = 64;
    public static final long MAX_BYTES_PER_STEP = 256 * 1024;

    private static final int FRESH = Integer.MIN_VALUE;

    private final Map<V, Viewer> viewers = new HashMap<>();
    private final SubtitleChoice.Memory remembered;

    public SubtitleViewers() {
        this(new SubtitleChoice.Memory());
    }

    // The receiver's memory, so a choice outlives the viewer walking away and the relay being stopped.
    public SubtitleViewers(SubtitleChoice.Memory remembered) {
        this.remembered = remembered;
    }

    private String memoryKey(V id, String track) {
        return id + "\u001F" + track;
    }

    // A choice belongs to the track it was made for; a different track starts again from Auto.
    public synchronized boolean choose(V id, String track, String choice) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        String chosen = choice == null ? SubtitleChoice.AUTO : choice;
        if (Objects.equals(viewer.track, track) && chosen.equals(viewer.choice)) return false;
        viewer.track = track;
        viewer.choice = chosen;
        if (track != null) remembered.put(memoryKey(id, track), chosen);
        return true;
    }

    public synchronized boolean language(V id, String language) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        boolean changed = !viewer.languageKnown || !Objects.equals(viewer.language, language);
        viewer.language = language;
        viewer.languageKnown = true;
        return changed;
    }

    public synchronized boolean knowsLanguage(V id) {
        Viewer viewer = viewers.get(id);
        return viewer != null && viewer.languageKnown;
    }

    public synchronized void retain(Collection<V> present) {
        viewers.keySet().retainAll(present);
    }

    public synchronized boolean has(V id) {
        return viewers.containsKey(id);
    }

    public synchronized String resolve(V id, String track, List<SubtitleChoice.Option> options,
                                       Function<String, String> autoKeyFor) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        if (!Objects.equals(viewer.track, track)) {
            viewer.track = track;
            viewer.choice = track == null ? SubtitleChoice.AUTO : remembered.get(memoryKey(id, track));
        }
        viewer.autoKey = autoKeyFor.apply(viewer.language);
        viewer.key = SubtitleChoice.resolve(viewer.choice, options, viewer.autoKey).orElse(null);
        return viewer.key;
    }

    public synchronized String key(V id) {
        Viewer viewer = viewers.get(id);
        return viewer == null ? null : viewer.key;
    }

    public synchronized String choice(V id) {
        Viewer viewer = viewers.get(id);
        return viewer == null ? SubtitleChoice.AUTO : viewer.choice;
    }

    public synchronized String autoKey(V id) {
        Viewer viewer = viewers.get(id);
        return viewer == null ? null : viewer.autoKey;
    }

    public synchronized boolean optionsChanged(V id, Object options) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        if (Objects.equals(viewer.lastOptions, options)) return false;
        viewer.lastOptions = options;
        return true;
    }

    public synchronized void clearOptions() {
        for (Viewer viewer : viewers.values()) viewer.lastOptions = null;
    }

    public synchronized void start(V id, int generation) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        viewer.generation = generation;
        viewer.shareId = FRESH;
        viewer.forget();
    }

    // A changed key resets this viewer's cues alone; every other viewer keeps theirs.
    // A picture cue passes the viewer's own gate last, so a step stops at the first picture they cannot take yet.
    public synchronized Step clock(V id, int generation, int shareId, List<SubtitleCue> cues, long millis,
                                   long horizonMillis, Function<SubtitleCue, Take> pictures) {
        Viewer viewer = viewers.computeIfAbsent(id, unused -> new Viewer());
        boolean reset = false;
        if (viewer.generation != generation || viewer.shareId != shareId) {
            reset = viewer.generation == generation && viewer.shareId != FRESH;
            viewer.generation = generation;
            viewer.shareId = shareId;
            viewer.forget();
        }
        List<SubtitleCue> due = null;
        long bytes = 0;
        for (int i = 0; i < cues.size() && cues.get(i).startMs() <= horizonMillis; i++) {
            SubtitleCue cue = cues.get(i);
            if (cue.endMs() <= millis) continue;
            long key = cue.key();
            if (viewer.sent.contains(key)) continue;
            long size = SubtitleBudget.bytesOf(cue);
            if (due != null && (due.size() >= MAX_CUES_PER_STEP || bytes + size > MAX_BYTES_PER_STEP)) break;
            if (!viewer.mayHold(millis)) break;
            Take take = cue.isPicture() ? pictures.apply(cue) : Take.SEND;
            if (take == Take.WAIT) break;
            // One passed unsent is recorded as if held, so it is not asked again.
            viewer.hold(cue, key);
            if (take == Take.SKIP) continue;
            bytes += size;
            if (due == null) due = new ArrayList<>();
            due.add(cue);
        }
        if (!reset && due == null) return Step.NOTHING;
        return new Step(reset, due == null ? List.of() : due);
    }
}
