package com.nachtraben.soundstage.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

// The screens a load's walk passed this tick, per side: a wall whose chunk loads walks once, not once a screen.
final class LoadWalks {
    private static final LoadWalks SERVER = new LoadWalks();
    private static final LoadWalks CLIENT = new LoadWalks();

    private WeakReference<Level> level = new WeakReference<>(null);
    private long tick = Long.MIN_VALUE;
    private final Set<Key> covered = new HashSet<>();

    private record Key(long pos, Direction facing) {
    }

    private LoadWalks() {
    }

    // Each side's walks run on that side's own thread, so each side keeps its own.
    static LoadWalks of(Level level) {
        LoadWalks walks = level.isClientSide() ? CLIENT : SERVER;
        if (walks.level.get() != level || walks.tick != level.getGameTime()) {
            walks.level = new WeakReference<>(level);
            walks.tick = level.getGameTime();
            walks.covered.clear();
        }
        return walks;
    }

    // A screen gone this tick may load again before the tick ends; its walk is owed then.
    static void removed(Level level) {
        of(level).covered.clear();
    }

    boolean covered(BlockPos pos, Direction facing) {
        return covered.contains(new Key(pos.asLong(), facing));
    }

    void cover(BlockPos pos, Direction facing) {
        covered.add(new Key(pos.asLong(), facing));
    }
}
