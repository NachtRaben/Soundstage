package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.SpeakerAcoustics;

import java.util.List;

// The kind table: one KindSpec per row of the kinds data, and the one each of the game's speaker kinds plays as.
public final class Kinds {
    private final List<KindSpec> all;
    private final KindSpec[] byAcoustics;

    public Kinds(List<KindSpec> all) {
        this.all = List.copyOf(all);
        SpeakerAcoustics[] kinds = SpeakerAcoustics.values();
        this.byAcoustics = new KindSpec[kinds.length];
        for (SpeakerAcoustics kind : kinds) {
            KindSpec spec = find(this.all, kind.kindId());
            if (spec == null) throw new IllegalArgumentException("no kind " + kind.kindId() + " for " + kind.name());
            byAcoustics[kind.ordinal()] = spec;
        }
    }

    public List<KindSpec> all() {
        return all;
    }

    // Looked up by id at set-up time, never per tick.
    public KindSpec byId(String id) {
        KindSpec found = find(all, id);
        if (found == null) throw new IllegalArgumentException("no kind " + id);
        return found;
    }

    // The table's entry for one of the game's speaker kinds.
    public KindSpec of(SpeakerAcoustics kind) {
        return byAcoustics[kind.ordinal()];
    }

    private static KindSpec find(List<KindSpec> all, String id) {
        for (KindSpec k : all) if (k.id.equals(id)) return k;
        return null;
    }
}
