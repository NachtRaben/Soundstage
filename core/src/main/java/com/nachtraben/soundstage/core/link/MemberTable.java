package com.nachtraben.soundstage.core.link;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

// A receiver's members, changed on the server thread and read anywhere through an immutable snapshot. A member's
// events move only when one of its values changes, the revision when any entry or confirmation does.
public final class MemberTable {

    public static final int FORMAT = 1;

    // One counter for every table: a reloaded receiver never repeats a revision a listener already holds.
    private static final AtomicLong STAMPS = new AtomicLong();

    public record Snapshot(List<MemberEntry> members, long revision) {
        public static final Snapshot EMPTY = new Snapshot(List.of(), 0);
    }

    private final Map<MemberEntry.Key, MemberEntry> entries = new LinkedHashMap<>();
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    public Snapshot snapshot() {
        return snapshot;
    }

    // The newest stamp given so far: a member whose events are higher has changed since.
    public static long stamp() {
        return STAMPS.get();
    }

    public long revision() {
        return snapshot.revision();
    }

    public List<MemberEntry> members() {
        return snapshot.members();
    }

    public MemberEntry get(long pos, boolean screen) {
        return entries.get(new MemberEntry.Key(pos, screen));
    }

    public boolean contains(long pos, boolean screen) {
        return entries.containsKey(new MemberEntry.Key(pos, screen));
    }

    public int size() {
        return entries.size();
    }

    // A link: the member joins, or its entry takes the values given, confirmed as given.
    public boolean link(MemberEntry seen) {
        MemberEntry held = entries.get(seen.key());
        if (held == null) {
            entries.put(seen.key(), seen.withBookkeeping(STAMPS.incrementAndGet(), seen.validated()));
            publish();
            return true;
        }
        return replace(held, seen, seen.validated());
    }

    // The member's own data, read where it stands: only a listed member takes it, and it confirms the member.
    public boolean refresh(MemberEntry seen) {
        MemberEntry held = entries.get(seen.key());
        return held != null && replace(held, seen, true);
    }

    // A listed member whose own data no longer names this receiver keeps its place but is no longer confirmed.
    public boolean unconfirm(long pos, boolean screen) {
        MemberEntry held = entries.get(new MemberEntry.Key(pos, screen));
        return held != null && replace(held, held, false);
    }

    public boolean remove(long pos, boolean screen) {
        if (entries.remove(new MemberEntry.Key(pos, screen)) == null) return false;
        publish();
        return true;
    }

    public boolean removeAll(boolean screens) {
        if (!entries.keySet().removeIf(key -> key.screen() == screens)) return false;
        publish();
        return true;
    }

    // Entries read back from a save: none is confirmed until its member is read again.
    public void load(Collection<MemberEntry> saved) {
        entries.clear();
        long newest = 0;
        for (MemberEntry entry : saved) {
            entries.putIfAbsent(entry.key(), entry.withBookkeeping(entry.events(), false));
            newest = Math.max(newest, entry.events());
        }
        STAMPS.accumulateAndGet(newest, Math::max);
        publish();
    }

    private boolean replace(MemberEntry held, MemberEntry seen, boolean validated) {
        boolean values = !held.sameValues(seen);
        if (!values && held.validated() == validated) return false;
        long events = values ? STAMPS.incrementAndGet() : held.events();
        entries.put(held.key(), seen.withBookkeeping(events, validated));
        publish();
        return true;
    }

    private void publish() {
        snapshot = new Snapshot(List.copyOf(entries.values()), STAMPS.incrementAndGet());
    }
}
