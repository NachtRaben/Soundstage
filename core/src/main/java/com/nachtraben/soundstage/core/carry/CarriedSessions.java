package com.nachtraben.soundstage.core.carry;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

public final class CarriedSessions<S> {
    public static final int SLOTS = 1024;
    public static final int MAX_KEPT = 512;
    public static final int MAX_KEPT_PER_OWNER = 32;
    public static final long EXPIRY_MILLIS = 90L * 24 * 60 * 60 * 1000;

    public enum Where { KEPT, LIVE, PLACED }

    public enum Outcome { LIVE, ELSEWHERE, FULL }

    // id is the stack's own, or a new one for a stack that had none, or that copied a placed speaker or another
    // player's kept one.
    public record Start<T>(Outcome outcome, UUID id, int slot, T state) {}

    public record Placement<T>(UUID id, T state) {}

    public record Saved<T>(UUID id, Where where, UUID owner, long used, T state) {}

    private static final class Entry<T> {
        final UUID owner;
        Where where;
        T state;
        UUID holder;
        int slot = -1;
        long used;

        Entry(UUID owner) {
            this.owner = owner;
        }
    }

    private final Map<UUID, Entry<S>> entries = new HashMap<>();
    private final Map<UUID, UUID> liveByHolder = new HashMap<>();
    private final BitSet slots = new BitSet(SLOTS);
    private final Supplier<UUID> ids;

    public CarriedSessions() {
        this(UUID::randomUUID);
    }

    public CarriedSessions(Supplier<UUID> ids) {
        this.ids = ids;
    }

    public UUID liveFor(UUID holder) {
        return liveByHolder.get(holder);
    }

    public Where where(UUID id) {
        Entry<S> entry = id == null ? null : entries.get(id);
        return entry == null ? null : entry.where;
    }

    public UUID holder(UUID id) {
        Entry<S> entry = id == null ? null : entries.get(id);
        return entry == null ? null : entry.holder;
    }

    public S kept(UUID id) {
        Entry<S> entry = id == null ? null : entries.get(id);
        return entry == null || entry.where != Where.KEPT ? null : entry.state;
    }

    public int size() {
        return entries.size();
    }

    public Start<S> start(UUID id, UUID holder, S fresh, long now) {
        Entry<S> entry = id == null ? null : entries.get(id);
        if (entry != null && entry.where == Where.LIVE) {
            if (!holder.equals(entry.holder)) return new Start<>(Outcome.ELSEWHERE, id, -1, null);
            entry.used = now;
            return new Start<>(Outcome.LIVE, id, entry.slot, entry.state);
        }
        if (liveByHolder.containsKey(holder)) {
            throw new IllegalStateException("A holder's live speaker is paused before another starts");
        }
        int slot = slots.nextClearBit(0);
        if (slot >= SLOTS) return new Start<>(Outcome.FULL, id, -1, null);
        if (entry != null && entry.where == Where.KEPT && !holder.equals(entry.owner)) {
            // Another player's kept speaker is copied, state and all, so the record of whoever kept it stays theirs:
            // a creative pick or a duplicated stack may still name it, and the expiry sweep clears it otherwise.
            fresh = entry.state;
            id = null;
        }
        if (id == null || entry != null && entry.where == Where.PLACED) {
            id = ids.get();
            entry = null;
        }
        if (entry == null) entry = create(id, holder, Where.LIVE, fresh, now, true);
        slots.set(slot);
        entry.where = Where.LIVE;
        entry.holder = holder;
        entry.slot = slot;
        entry.used = now;
        liveByHolder.put(holder, id);
        return new Start<>(Outcome.LIVE, id, slot, entry.state);
    }

    public void pause(UUID id, S state, long now) {
        Entry<S> entry = id == null ? null : entries.get(id);
        if (entry == null || entry.where != Where.LIVE) return;
        release(entry);
        entry.where = Where.KEPT;
        entry.state = state;
        entry.used = now;
    }

    public Placement<S> place(UUID stackId, UUID placer, S live, long now) {
        Entry<S> entry = stackId == null ? null : entries.get(stackId);
        boolean copy = stackId == null || entry != null && (entry.where == Where.PLACED
                || entry.where == Where.LIVE && !placer.equals(entry.holder));
        if (copy) {
            UUID id = ids.get();
            create(id, placer, Where.PLACED, null, now, true);
            return new Placement<>(id, null);
        }
        if (entry == null) {
            create(stackId, placer, Where.PLACED, null, now, true);
            return new Placement<>(stackId, null);
        }
        S state = entry.where == Where.LIVE ? live : entry.state;
        if (entry.where == Where.LIVE) release(entry);
        entry.where = Where.PLACED;
        entry.state = null;
        entry.used = now;
        return new Placement<>(stackId, state);
    }

    // A player counts as the remover only when the removal leaves them the item that carries the record.
    public static UUID hand(UUID player, boolean leavesItem) {
        return leavesItem ? player : null;
    }

    // remover is the player whose hand takes the block, null for anything else (a command, an explosion). Only its
    // placer's own hand, scooping or mining it, may push out a speaker the placer keeps.
    public UUID unplace(UUID id, UUID owner, UUID remover, S state, long now) {
        Entry<S> entry = id == null ? null : entries.get(id);
        if (id == null || entry != null && entry.where != Where.PLACED) {
            id = ids.get();
            entry = null;
        }
        if (entry != null) entries.remove(id);
        UUID placer = entry != null ? entry.owner : owner;
        create(id, placer, Where.KEPT, state, now, remover != null && remover.equals(placer));
        return id;
    }

    public void touch(UUID id, long now) {
        Entry<S> entry = id == null ? null : entries.get(id);
        if (entry != null) entry.used = Math.max(entry.used, now);
    }

    public int expire(long now) {
        int before = entries.size();
        entries.values().removeIf(entry -> entry.where != Where.LIVE && now - entry.used > EXPIRY_MILLIS);
        return before - entries.size();
    }

    public List<Saved<S>> saved(Function<UUID, S> live) {
        List<Saved<S>> out = new ArrayList<>(entries.size());
        for (Map.Entry<UUID, Entry<S>> each : entries.entrySet()) {
            Entry<S> entry = each.getValue();
            boolean isLive = entry.where == Where.LIVE;
            S state = isLive ? live.apply(each.getKey()) : entry.state;
            out.add(new Saved<>(each.getKey(), isLive ? Where.KEPT : entry.where, entry.owner, entry.used,
                    state == null && isLive ? entry.state : state));
        }
        return out;
    }

    public void restore(Saved<S> saved) {
        if (saved.id() == null || saved.owner() == null || entries.containsKey(saved.id())) return;
        Where where = saved.where() == Where.PLACED ? Where.PLACED : Where.KEPT;
        create(saved.id(), saved.owner(), where, where == Where.PLACED ? null : saved.state(), saved.used(), true);
    }

    public void clear() {
        entries.clear();
        liveByHolder.clear();
        slots.clear();
    }

    // A record that may not evict takes only a free place under the caps, or is not kept at all: a speaker removed by
    // anything but its placer's hand never pushes out one its placer keeps.
    private Entry<S> create(UUID id, UUID owner, Where where, S state, long now, boolean mayEvict) {
        Entry<S> entry = new Entry<>(owner);
        entry.where = where;
        entry.state = state;
        entry.used = now;
        entries.put(id, entry);
        if (!mayEvict && (counted(owner) > MAX_KEPT_PER_OWNER || counted(null) > MAX_KEPT)) {
            entries.remove(id);
            return entry;
        }
        while (counted(owner) > MAX_KEPT_PER_OWNER && evictOldest(owner, id)) {
        }
        while (counted(null) > MAX_KEPT && evictOldest(null, id)) {
        }
        return entry;
    }

    private void release(Entry<S> entry) {
        if (entry.slot >= 0) slots.clear(entry.slot);
        if (entry.holder != null) liveByHolder.remove(entry.holder);
        entry.slot = -1;
        entry.holder = null;
    }

    // Kept and live records count against the caps; a placed one holds no queue, so it never costs a kept one.
    private int counted(UUID owner) {
        int count = 0;
        for (Entry<S> entry : entries.values()) {
            if (entry.where != Where.PLACED && (owner == null || owner.equals(entry.owner))) count++;
        }
        return count;
    }

    private boolean evictOldest(UUID owner, UUID keep) {
        UUID oldest = null;
        long used = Long.MAX_VALUE;
        for (Map.Entry<UUID, Entry<S>> each : entries.entrySet()) {
            Entry<S> entry = each.getValue();
            if (entry.where != Where.KEPT || each.getKey().equals(keep)) continue;
            if (owner != null && !owner.equals(entry.owner)) continue;
            if (entry.used < used) {
                used = entry.used;
                oldest = each.getKey();
            }
        }
        if (oldest == null) return false;
        entries.remove(oldest);
        return true;
    }
}
