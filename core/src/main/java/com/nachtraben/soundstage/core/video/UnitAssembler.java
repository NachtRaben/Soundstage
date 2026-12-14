package com.nachtraben.soundstage.core.video;

import java.util.function.LongPredicate;

// Puts a unit that crossed the connection in pieces back together. One unit is open at a time: the pieces of a
// unit arrive in order, and a piece that does not continue the open one drops it, to wait for a whole unit.
public final class UnitAssembler {

    public record Unit(long ptsMillis, boolean keyframe, byte[] data) {
    }

    private final int maxUnit;
    private byte[] open;
    private int received;
    private int generation;
    private long ptsMillis;
    private boolean keyframe;

    public UnitAssembler(int maxUnit) {
        this.maxUnit = maxUnit;
    }

    // What the open unit holds, so a budget can count it.
    public long pendingBytes() {
        return open == null ? 0 : open.length;
    }

    public void clear() {
        open = null;
        received = 0;
    }

    // `mayHold` is asked for the unit's whole size before anything is allocated for it. Returns the unit once its
    // last piece is in, null until then and when the piece is not wanted.
    public Unit accept(int generation, long ptsMillis, boolean keyframe, int total, int offset, byte[] piece,
                       LongPredicate mayHold) {
        if (offset == 0) {
            clear();
            if (total <= 0 || total > maxUnit || piece.length > total) return null;
            if (!mayHold.test(total)) return null;
            open = new byte[total];
            this.generation = generation;
            this.ptsMillis = ptsMillis;
            this.keyframe = keyframe;
        } else if (open == null || generation != this.generation || ptsMillis != this.ptsMillis
                || keyframe != this.keyframe || total != open.length || offset != received) {
            clear();
            return null;
        }
        if (piece.length > open.length - received) {
            clear();
            return null;
        }
        System.arraycopy(piece, 0, open, received, piece.length);
        received += piece.length;
        if (received < open.length) return null;
        Unit whole = new Unit(this.ptsMillis, this.keyframe, open);
        clear();
        return whole;
    }
}
