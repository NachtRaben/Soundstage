package com.nachtraben.soundstage.core;

import java.util.Arrays;

public final class DrawOrder {
    private static final int EMPTY = -1;

    private int draws;
    private int groups;
    private int[] drawGroup = new int[64];
    private int[] groupLayer = new int[16];
    private int[] groupType = new int[16];
    private int[] groupTurn = new int[16];
    private int[] groupCount = new int[16];
    private int[] groupCursor = new int[16];
    private int[] rankToGroup = new int[16];
    private int[] keyBase = new int[16];
    private int[] table = filled(32);
    private int[] placed = new int[64];
    private int lastGroup = EMPTY;

    public void begin() {
        draws = 0;
        groups = 0;
        lastGroup = EMPTY;
        Arrays.fill(table, EMPTY);
    }

    public int count() {
        return draws;
    }

    // A type is a small non-negative index; a turn is any int, such as turn() of a normal matrix.
    public void add(int type, int turn) {
        add(0, type, turn);
    }

    // A layer is a small non-negative index, drawn before every higher one whatever the types.
    public void add(int layer, int type, int turn) {
        int group = lastGroup;
        if (group == EMPTY || groupLayer[group] != layer || groupType[group] != type || groupTurn[group] != turn) {
            group = find(layer, type, turn);
        }
        if (draws == drawGroup.length) drawGroup = Arrays.copyOf(drawGroup, draws * 2);
        drawGroup[draws++] = group;
        groupCount[group]++;
        lastGroup = group;
    }

    // Draw indices in drawing order: layers in turn, types contiguous within one, then groups in first-seen order, each
    // draw kept in the order it was added. Valid up to count() until the next begin().
    public int[] place() {
        if (placed.length < draws) placed = new int[Math.max(draws, placed.length * 2)];
        rankGroups();
        int running = 0;
        for (int rank = 0; rank < groups; rank++) {
            int group = rankToGroup[rank];
            groupCursor[group] = running;
            running += groupCount[group];
        }
        for (int i = 0; i < draws; i++) placed[groupCursor[drawGroup[i]]++] = i;
        return placed;
    }

    private void rankGroups() {
        int types = 0;
        int layers = 0;
        for (int g = 0; g < groups; g++) {
            types = Math.max(types, groupType[g] + 1);
            layers = Math.max(layers, groupLayer[g] + 1);
        }
        int keys = layers * types;
        if (keyBase.length < keys) keyBase = new int[Math.max(keys, keyBase.length * 2)];
        Arrays.fill(keyBase, 0, keys, 0);
        for (int g = 0; g < groups; g++) keyBase[key(g, types)]++;
        int start = 0;
        for (int k = 0; k < keys; k++) {
            int size = keyBase[k];
            keyBase[k] = start;
            start += size;
        }
        for (int g = 0; g < groups; g++) rankToGroup[keyBase[key(g, types)]++] = g;
    }

    private int key(int group, int types) {
        return groupLayer[group] * types + groupType[group];
    }

    private int find(int layer, int type, int turn) {
        int mask = table.length - 1;
        int slot = slotOf(layered(layer, type), turn, mask);
        while (table[slot] != EMPTY) {
            int group = table[slot];
            if (groupLayer[group] == layer && groupType[group] == type && groupTurn[group] == turn) return group;
            slot = (slot + 1) & mask;
        }
        if (groups == groupType.length) growGroups();
        int group = groups++;
        groupLayer[group] = layer;
        groupType[group] = type;
        groupTurn[group] = turn;
        groupCount[group] = 0;
        table[slot] = group;
        if (groups * 2 > table.length) growTable();
        return group;
    }

    private void growGroups() {
        int size = groups * 2;
        groupLayer = Arrays.copyOf(groupLayer, size);
        groupType = Arrays.copyOf(groupType, size);
        groupTurn = Arrays.copyOf(groupTurn, size);
        groupCount = Arrays.copyOf(groupCount, size);
        groupCursor = Arrays.copyOf(groupCursor, size);
        rankToGroup = Arrays.copyOf(rankToGroup, size);
    }

    private void growTable() {
        table = filled(table.length * 2);
        int mask = table.length - 1;
        for (int g = 0; g < groups; g++) {
            int slot = slotOf(layered(groupLayer[g], groupType[g]), groupTurn[g], mask);
            while (table[slot] != EMPTY) slot = (slot + 1) & mask;
            table[slot] = g;
        }
    }

    private static int[] filled(int size) {
        int[] array = new int[size];
        Arrays.fill(array, EMPTY);
        return array;
    }

    private static int layered(int layer, int type) {
        return layer * 0x632BE5AB + type;
    }

    static int slotOf(int type, int turn, int mask) {
        int h = type * 0x9E3779B1 ^ turn * 0x85EBCA6B;
        return (h ^ (h >>> 15)) & mask;
    }

    // The nine entries of a normal matrix as one int; -0 counts as 0, so a mirrored zero does not split a group.
    public static int turn(float m00, float m01, float m02, float m10, float m11, float m12,
                           float m20, float m21, float m22) {
        int h = bits(m00);
        h = h * 31 + bits(m01);
        h = h * 31 + bits(m02);
        h = h * 31 + bits(m10);
        h = h * 31 + bits(m11);
        h = h * 31 + bits(m12);
        h = h * 31 + bits(m20);
        h = h * 31 + bits(m21);
        return h * 31 + bits(m22);
    }

    static int bits(float v) {
        return Float.floatToIntBits(v == 0f ? 0f : v);
    }
}
