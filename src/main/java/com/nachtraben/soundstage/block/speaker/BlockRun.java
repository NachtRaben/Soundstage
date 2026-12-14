package com.nachtraben.soundstage.block.speaker;

public final class BlockRun {
    // Far past any real build; it bounds the scan so a long wall of blocks cannot stall a frame.
    public static final int SCAN_LIMIT = 64;
    public static final Place SINGLE = new Place(0, 1);

    private BlockRun() {}

    @FunctionalInterface
    public interface Neighbour {
        boolean matches(int offset);
    }

    public record Place(int index, int length) {
        public boolean isLeader() {
            return index == 0;
        }
    }

    public static Place locate(Neighbour neighbour, int groupSize) {
        int before = 0;
        while (before < SCAN_LIMIT && neighbour.matches(-(before + 1))) before++;
        int after = 0;
        while (after < SCAN_LIMIT && neighbour.matches(after + 1)) after++;
        int groupStart = before / groupSize * groupSize;
        int runLength = before + after + 1;
        return new Place(before - groupStart, Math.min(groupSize, runLength - groupStart));
    }
}
