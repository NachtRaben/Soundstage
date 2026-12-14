package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.carry.CarriedSessions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import java.util.concurrent.atomic.AtomicIntegerArray;

// A carried speaker plays at slot n of a bounded counter, (n, VIRTUAL_Y, 0), below every world's lowest block.
public final class PortableAudio {
    public static final int VIRTUAL_Y = -2048;
    public static final int SLOTS = CarriedSessions.SLOTS;

    public static final CarrierTable SERVER = new CarrierTable();
    public static final CarrierTable CLIENT = new CarrierTable();

    private PortableAudio() {}

    public static BlockPos virtualPos(int slot) {
        return new BlockPos(slot, VIRTUAL_Y, 0);
    }

    public static boolean isVirtualPos(BlockPos pos) {
        return slot(pos) >= 0;
    }

    public static int slot(BlockPos pos) {
        return pos == null ? -1 : slot(pos.getX(), pos.getY(), pos.getZ());
    }

    public static int slot(int x, int y, int z) {
        return y == VIRTUAL_Y && z == 0 && x >= 0 && x < SLOTS ? x : -1;
    }

    public static boolean heldBy(Entity player, BlockPos pos) {
        int slot = slot(pos);
        if (player == null || slot < 0) return false;
        CarrierTable table = player.level().isClientSide() ? CLIENT : SERVER;
        return table.carrier(slot) == player.getId();
    }

    public static final class CarrierTable {
        // The entity id plus one, so a fresh table means nobody.
        private final AtomicIntegerArray carriers = new AtomicIntegerArray(SLOTS);

        public void set(int slot, int entityId) {
            if (slot >= 0 && slot < SLOTS) carriers.set(slot, entityId + 1);
        }

        public void clear(int slot) {
            if (slot >= 0 && slot < SLOTS) carriers.set(slot, 0);
        }

        public int carrier(int slot) {
            if (slot < 0 || slot >= SLOTS) return -1;
            int stored = carriers.get(slot);
            return stored == 0 ? -1 : stored - 1;
        }

        public void clearAll() {
            for (int i = 0; i < SLOTS; i++) carriers.set(i, 0);
        }
    }
}
