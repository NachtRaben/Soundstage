package com.nachtraben.soundstage.core.video;

import java.util.Collection;
import java.util.function.LongPredicate;

public final class SoundbarDock {

    public static final float BAND_UNITS = 3.6f;
    public static final long NONE = Long.MIN_VALUE;

    private SoundbarDock() {}

    // The screen whose dock counts: the lowest row, then the lowest column, so a wall that joined two docks has one.
    public static long primary(Collection<Long> holderCells) {
        long best = NONE;
        for (long cell : holderCells) {
            if (best == NONE || before(cell, best)) best = cell;
        }
        return best;
    }

    public static boolean canDock(Collection<Long> holderCells) {
        return holderCells.isEmpty();
    }

    public static long heir(DisplayLayout layout, int removedCol, int removedRow) {
        long best = NONE;
        for (int row = 0; row < layout.heightCells(); row++) {
            for (int col = 0; col < layout.widthCells(); col++) {
                if ((col == removedCol && row == removedRow) || !layout.contains(col, row)) continue;
                long cell = DisplayLayout.pack(col, row);
                if (best == NONE || before(cell, best)) best = cell;
            }
        }
        return best;
    }

    // One answer for both the loot roll and the removal, so a bar never drops and docks again on the heir.
    public static boolean handsOver(boolean docked, long heirCell, boolean heirAvailable) {
        return docked && heirCell != NONE && heirAvailable;
    }

    public static boolean dropsBar(boolean docked, long heirCell, boolean heirAvailable) {
        return docked && !handsOver(docked, heirCell, heirAvailable);
    }

    public static double rightOf(DisplayLayout layout, int col) {
        return layout.widthCells() * 0.5 - (col + 0.5);
    }

    // A side of the wall that meets a place not loaded may go on there, so the width read now is not the wall's.
    public static boolean wallKnown(DisplayLayout layout, LongPredicate notLoaded) {
        for (int row = 0; row < layout.heightCells(); row++) {
            for (int col = 0; col < layout.widthCells(); col++) {
                if (!layout.contains(col, row)) continue;
                for (int side = -1; side <= 1; side += 2) {
                    if (!layout.contains(col + side, row) && notLoaded.test(DisplayLayout.pack(col + side, row))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // The bar's offset across the wall: what is read when the wall is known, else the last known one (NaN: none).
    public static double acrossOf(double read, boolean wallKnown, double lastKnown) {
        return wallKnown || Double.isNaN(lastKnown) ? read : lastKnown;
    }

    public static double upFrom(int row) {
        return BAND_UNITS / 32.0 - row - 0.5;
    }

    private static boolean before(long a, long b) {
        int ar = DisplayLayout.unpackRow(a), br = DisplayLayout.unpackRow(b);
        return ar < br || (ar == br && DisplayLayout.unpackCol(a) < DisplayLayout.unpackCol(b));
    }
}
