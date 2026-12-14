package com.nachtraben.soundstage.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

// Pooled objects handed out by turn, so each one serves draws of the same turn from frame to frame; or, by position, in
// the order they are taken, for objects that keep nothing of a turn. Turns are compared whole; the hash is the bucket.
public final class TurnPool<E> {
    private static final int EMPTY = -1;
    private static final int KEEP_FRAMES = 120;
    private static final int TURN = 9;

    private final Supplier<E> factory;
    private final boolean byTurn;
    private int groups;
    private int[] groupHash = new int[16];
    private int[] groupTurn = new int[16 * TURN];
    private int[] groupUsed = new int[16];
    private long[] groupSeen = new long[16];
    private final List<List<E>> groupItems = new ArrayList<>();
    private int[] table = filled(32);
    private int lastGroup = EMPTY;
    private long frame;

    private TurnPool(Supplier<E> factory, boolean byTurn) {
        this.factory = factory;
        this.byTurn = byTurn;
        if (!byTurn) {
            groups = 1;
            groupItems.add(new ArrayList<>());
        }
    }

    public static <E> TurnPool<E> byTurn(Supplier<E> factory) {
        return new TurnPool<>(factory, true);
    }

    public static <E> TurnPool<E> byPosition(Supplier<E> factory) {
        return new TurnPool<>(factory, false);
    }

    // A turn is a normal matrix's nine entries, in DrawOrder.turn()'s order. Valid until the next endFrame().
    public E take(float[] turn) {
        int group = byTurn ? groupOf(turn) : 0;
        groupSeen[group] = frame;
        List<E> items = groupItems.get(group);
        int used = groupUsed[group]++;
        if (used == items.size()) items.add(factory.get());
        return items.get(used);
    }

    // Takes every object back. A turn unused for KEEP_FRAMES frames gives its objects up.
    public void endFrame() {
        boolean stale = false;
        for (int g = 0; g < groups; g++) {
            groupUsed[g] = 0;
            if (byTurn && frame - groupSeen[g] >= KEEP_FRAMES) stale = true;
        }
        frame++;
        lastGroup = EMPTY;
        if (stale) dropStale();
    }

    public int turns() {
        return groups;
    }

    private int groupOf(float[] turn) {
        int group = lastGroup;
        if (group == EMPTY || !same(group, turn)) group = find(turn);
        lastGroup = group;
        return group;
    }

    private boolean same(int group, float[] turn) {
        int at = group * TURN;
        for (int i = 0; i < TURN; i++) {
            if (groupTurn[at + i] != DrawOrder.bits(turn[i])) return false;
        }
        return true;
    }

    private int find(float[] turn) {
        int hash = DrawOrder.turn(turn[0], turn[1], turn[2], turn[3], turn[4], turn[5], turn[6], turn[7], turn[8]);
        int mask = table.length - 1;
        int slot = slotOf(hash, mask);
        while (table[slot] != EMPTY) {
            int group = table[slot];
            if (groupHash[group] == hash && same(group, turn)) return group;
            slot = (slot + 1) & mask;
        }
        if (groups == groupHash.length) grow(groups * 2);
        int group = groups++;
        groupHash[group] = hash;
        for (int i = 0; i < TURN; i++) groupTurn[group * TURN + i] = DrawOrder.bits(turn[i]);
        groupUsed[group] = 0;
        groupSeen[group] = frame;
        groupItems.add(new ArrayList<>());
        table[slot] = group;
        if (groups * 2 > table.length) rehash(table.length * 2);
        return group;
    }

    private void dropStale() {
        int kept = 0;
        for (int g = 0; g < groups; g++) {
            if (frame - 1 - groupSeen[g] >= KEEP_FRAMES) continue;
            groupHash[kept] = groupHash[g];
            System.arraycopy(groupTurn, g * TURN, groupTurn, kept * TURN, TURN);
            groupSeen[kept] = groupSeen[g];
            groupItems.set(kept, groupItems.get(g));
            kept++;
        }
        groupItems.subList(kept, groups).clear();
        groups = kept;
        rehash(table.length);
    }

    private void grow(int size) {
        groupHash = Arrays.copyOf(groupHash, size);
        groupTurn = Arrays.copyOf(groupTurn, size * TURN);
        groupUsed = Arrays.copyOf(groupUsed, size);
        groupSeen = Arrays.copyOf(groupSeen, size);
    }

    private void rehash(int size) {
        if (table.length == size) {
            Arrays.fill(table, EMPTY);
        } else {
            table = filled(size);
        }
        int mask = size - 1;
        for (int g = 0; g < groups; g++) {
            int slot = slotOf(groupHash[g], mask);
            while (table[slot] != EMPTY) slot = (slot + 1) & mask;
            table[slot] = g;
        }
    }

    private static int[] filled(int size) {
        int[] array = new int[size];
        Arrays.fill(array, EMPTY);
        return array;
    }

    private static int slotOf(int hash, int mask) {
        int h = hash * 0x85EBCA6B;
        return (h ^ (h >>> 15)) & mask;
    }
}
