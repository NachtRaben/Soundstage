package com.nachtraben.soundstage.core;

import com.sedmelluq.discord.lavaplayer.track.AudioTrack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

public final class TrackQueue {

    // addedBy is the player who added the track, or null; it is not saved with the receiver.
    // round is the shuffle round the entry plays in; the list order stays the order songs were added.
    public record Entry(long id, AudioTrack track, String encoded, UUID addedBy, long round) {
    }

    // A saved track decoded again, with the saved form it came from, which is already its encoding.
    public record Kept(AudioTrack track, String encoded) {
    }

    // The entries as they stood, ids, rounds and the takeover mark included, and the revision they stood at.
    public record Saved(List<Entry> entries, long resumes, long revision, long round, long avoid) {
        public Saved {
            entries = List.copyOf(entries);
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    // One count for every queue, so an id a page still holds from a session made again never names another track.
    private static final AtomicLong NEXT_ID = new AtomicLong(1);
    private final Function<AudioTrack, String> encoder;
    private final Random random;
    private long revision;
    // The entry a takeover interrupted, at the head: shuffle does not skip it. Anything else put at the head clears it.
    private long resumes = -1;
    // The round of the entry last polled, and the entry put back last: a new round's first shuffled pick skips it.
    private long round;
    private long avoid = -1;
    // The earliest round among the entries, worked out again only after an entry leaves: adding never lowers it.
    private long earliest;
    private boolean earliestKnown;

    public TrackQueue(Function<AudioTrack, String> encoder) {
        this(encoder, new Random());
    }

    public TrackQueue(Function<AudioTrack, String> encoder, Random random) {
        this.encoder = encoder;
        this.random = random;
    }

    public Entry add(AudioTrack track) {
        return add(track, null);
    }

    public Entry add(AudioTrack track, UUID addedBy) {
        synchronized (entries) {
            return append(track, addedBy, earliestRound());
        }
    }

    // Repeat queue's put-back: the song waits for the next round, which will not open with it while others wait.
    public Entry addNextRound(AudioTrack track, UUID addedBy) {
        synchronized (entries) {
            Entry entry = append(track, addedBy, Math.max(round + 1, earliestRound()));
            avoid = entry.id();
            return entry;
        }
    }

    // Saved entries put back after the queue was made again: their encoding is kept, and the round is found once.
    public void addSaved(List<Kept> kept, boolean resumesFirst) {
        if (kept.isEmpty()) return;
        synchronized (entries) {
            long entryRound = earliestRound();
            for (int i = 0; i < kept.size(); i++) {
                Kept k = kept.get(i);
                Entry entry = new Entry(NEXT_ID.getAndIncrement(), k.track(), k.encoded(), null, entryRound);
                if (i == 0 && resumesFirst) {
                    entries.add(0, entry);
                    resumes = entry.id();
                } else {
                    entries.add(entry);
                }
                joined(entryRound);
            }
            revision++;
        }
    }

    private Entry append(AudioTrack track, UUID addedBy, long entryRound) {
        Entry entry = new Entry(NEXT_ID.getAndIncrement(), track, encoder.apply(track), addedBy, entryRound);
        entries.add(entry);
        joined(entryRound);
        revision++;
        return entry;
    }

    private void joined(long entryRound) {
        if (entries.size() == 1) {
            earliest = entryRound;
            earliestKnown = true;
        } else if (earliestKnown) {
            earliest = Math.min(earliest, entryRound);
        }
    }

    private long earliestRound() {
        if (entries.isEmpty()) return round;
        if (!earliestKnown) {
            long low = Long.MAX_VALUE;
            for (int i = 0; i < entries.size(); i++) low = Math.min(low, entries.get(i).round());
            earliest = low;
            earliestKnown = true;
        }
        return earliest;
    }

    // At the head, and the next to play even with shuffle on, until it plays or is moved or removed.
    public Entry resumeFirst(AudioTrack track) {
        return resumeFirst(track, null);
    }

    public Entry resumeFirst(AudioTrack track, UUID addedBy) {
        synchronized (entries) {
            long entryRound = earliestRound();
            Entry entry = new Entry(NEXT_ID.getAndIncrement(), track, encoder.apply(track), addedBy, entryRound);
            entries.add(0, entry);
            joined(entryRound);
            resumes = entry.id();
            revision++;
            return entry;
        }
    }

    public Entry pollNext(boolean shuffle) {
        synchronized (entries) {
            if (entries.isEmpty()) return null;
            boolean pinned = entries.get(0).id() == resumes;
            int index = shuffle && !pinned ? pickInEarliestRound() : 0;
            resumes = -1;
            revision++;
            Entry picked = entries.remove(index);
            earliestKnown = false;
            round = Math.max(round, picked.round());
            return picked;
        }
    }

    private int pickInEarliestRound() {
        long earliest = earliestRound();
        long skip = earliest > round ? avoid : -1;
        int candidates = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.round() == earliest && e.id() != skip) candidates++;
        }
        if (candidates == 0) {
            skip = -1;
            for (int i = 0; i < entries.size(); i++) if (entries.get(i).round() == earliest) candidates++;
        }
        if (earliest > round) avoid = -1;
        int k = random.nextInt(candidates);
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.round() == earliest && e.id() != skip && k-- == 0) return i;
        }
        throw new IllegalStateException("no candidate in round " + earliest);
    }

    public boolean move(long id, int targetIndex) {
        synchronized (entries) {
            int current = indexOf(id);
            if (current < 0) return false;
            int clamped = Math.max(0, Math.min(targetIndex, entries.size() - 1));
            if (clamped == current) return false;
            if (id == resumes || clamped == 0) resumes = -1;
            entries.add(clamped, entries.remove(current));
            revision++;
            return true;
        }
    }

    public boolean remove(long id) {
        synchronized (entries) {
            int current = indexOf(id);
            if (current < 0) return false;
            if (id == resumes) resumes = -1;
            entries.remove(current);
            earliestKnown = false;
            revision++;
            return true;
        }
    }

    public Entry take(long id) {
        synchronized (entries) {
            int current = indexOf(id);
            if (current < 0) return null;
            if (id == resumes) resumes = -1;
            earliestKnown = false;
            revision++;
            return entries.remove(current);
        }
    }

    public void clear() {
        synchronized (entries) {
            if (!entries.isEmpty()) revision++;
            entries.clear();
            earliestKnown = false;
            resumes = -1;
            avoid = -1;
        }
    }

    public Saved save() {
        synchronized (entries) {
            return new Saved(entries, resumes, revision, round, avoid);
        }
    }

    // Puts the entries back exactly as saved, as one change.
    public void restore(Saved saved) {
        synchronized (entries) {
            entries.clear();
            entries.addAll(saved.entries());
            earliestKnown = false;
            resumes = saved.resumes();
            round = saved.round();
            avoid = saved.avoid();
            revision++;
        }
    }

    // Whether the head is the entry a takeover interrupted, for saving with the queue.
    public boolean resumesFirst() {
        synchronized (entries) {
            return !entries.isEmpty() && entries.get(0).id() == resumes;
        }
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    // Changes with every change to the entries, so a copy sent elsewhere is sent again only when it is out of date.
    public long revision() {
        synchronized (entries) {
            return revision;
        }
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    public List<Entry> snapshot() {
        synchronized (entries) {
            return new ArrayList<>(entries);
        }
    }

    private int indexOf(long id) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id() == id) return i;
        }
        return -1;
    }
}
