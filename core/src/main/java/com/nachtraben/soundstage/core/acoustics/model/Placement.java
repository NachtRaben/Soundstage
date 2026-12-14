package com.nachtraben.soundstage.core.acoustics.model;

// The faces a cabinet touches, its front coverage and clearance and its port choke, packed into one int.
public final class Placement {
    // A kind's usual place, which its table caps already count.
    public enum Usual {
        FREE(0, 0), FLOOR(1, 0), CEILING(1, 0), WALL(0, 1);

        public final int floorLike;
        public final int walls;

        Usual(int floorLike, int walls) {
            this.floorLike = floorLike;
            this.walls = walls;
        }
    }

    // The six axis-aligned world boundary planes in Minecraft's Direction order (bits 0..5).
    public enum Plane {
        DOWN(true), UP(true), NORTH(false), SOUTH(false), WEST(false), EAST(false);

        private final boolean floorLike;

        Plane(boolean floorLike) {
            this.floorLike = floorLike;
        }

        public int bit() {
            return 1 << ordinal();
        }

        public boolean floorLike() {
            return floorLike;
        }

        public boolean wall() {
            return !floorLike;
        }
    }

    // Unpacked placement state carried by one packed int.
    public record Measured(int planes, double coverage, double clearance, boolean portBlocked) {
        public Measured {
            planes &= PLANES_MASK;
            coverage = clamp01(coverage);
            clearance = clamp01(clearance);
        }

        public int floorLike() {
            return floorLikeCount(planes);
        }

        public int walls() {
            return wallCount(planes);
        }

        public boolean has(Plane plane) {
            return (planes & plane.bit()) != 0;
        }

        public int pack() {
            return Placement.pack(planes, coverage, clearance, portBlocked);
        }
    }

    public static final int UNMEASURED = 0;
    public static final int PLANES_MASK = 0x3F;
    public static final int FLOOR_CEILING_MASK = Plane.DOWN.bit() | Plane.UP.bit();
    public static final int WALL_MASK = Plane.NORTH.bit() | Plane.SOUTH.bit() | Plane.WEST.bit() | Plane.EAST.bit();
    // Packed int: bits 0..5 planes, bit 6 port choke, bit 7 measured, bits 8..15 coverage, bits 16..23 clearance.
    public static final int PORT_BIT = 1 << 6;
    public static final int MEASURED_BIT = 1 << 7;
    public static final int COVERAGE_SHIFT = 8;
    public static final int CLEARANCE_SHIFT = 16;
    public static final int VALID_MASK = PLANES_MASK | PORT_BIT | MEASURED_BIT
            | (0xFF << COVERAGE_SHIFT) | (0xFF << CLEARANCE_SHIFT);

    public static boolean measured(int packed) {
        return (packed & MEASURED_BIT) != 0;
    }

    public static boolean valid(int packed) {
        return packed == UNMEASURED || ((packed & MEASURED_BIT) != 0 && (packed & ~VALID_MASK) == 0);
    }

    public static int sanitize(int packed) {
        return (packed & MEASURED_BIT) == 0 ? UNMEASURED : packed & VALID_MASK;
    }

    private Placement() {
    }

    // Each boundary plane counts once per cabinet across every block it occupies.
    public static int combinePlanes(int existingPlanes, int blockPlaneMask) {
        return (existingPlanes | blockPlaneMask) & PLANES_MASK;
    }

    public static int combinePlanes(int... blockPlaneMasks) {
        if (blockPlaneMasks == null) return 0;
        int combined = 0;
        for (int mask : blockPlaneMasks) {
            combined |= mask;
        }
        return combined & PLANES_MASK;
    }

    // A speaker set into a niche: opposite faces both covered across its firing axis are the hole it sits in, part of
    // the wall it is set into, so they add no boundary of their own (a flush speaker radiates into half the space).
    public static int withoutNicheSides(int planes, Plane firingPlane) {
        int out = planes & PLANES_MASK;
        for (int pair : OPPOSITE_PAIRS) {
            if (firingPlane != null && (pair & firingPlane.bit()) != 0) continue;
            if ((out & pair) == pair) out &= ~pair;
        }
        return out;
    }

    private static final int[] OPPOSITE_PAIRS = {
        Plane.DOWN.bit() | Plane.UP.bit(), Plane.NORTH.bit() | Plane.SOUTH.bit(), Plane.WEST.bit() | Plane.EAST.bit()};

    // The firing face never grants boundary gain; a block on it muffles instead.
    public static int excludeFiring(int planes, Plane firingPlane) {
        int masked = planes & PLANES_MASK;
        return firingPlane == null ? masked : masked & ~firingPlane.bit();
    }

    public static int floorLikeCount(int planes) {
        return Integer.bitCount(planes & FLOOR_CEILING_MASK);
    }

    public static int wallCount(int planes) {
        return Integer.bitCount(planes & WALL_MASK);
    }

    public static int pack(int planes, double coverage, double clearance, boolean portBlocked) {
        int p = planes & PLANES_MASK;
        int cov = toByte(coverage);
        int clr = toByte(clearance);
        return MEASURED_BIT | p | (portBlocked ? PORT_BIT : 0) | (cov << COVERAGE_SHIFT) | (clr << CLEARANCE_SHIFT);
    }

    public static int pack(int[] blockPlaneMasks, Plane firingPlane, double coverage, double clearance,
                           boolean portBlocked) {
        int planes = excludeFiring(combinePlanes(blockPlaneMasks), firingPlane);
        return pack(planes, coverage, clearance, portBlocked);
    }

    public static Measured unpack(int packed) {
        return new Measured(planesMask(packed), coverage(packed), clearance(packed), portBlocked(packed));
    }

    public static int planesMask(int packed) {
        return packed & PLANES_MASK;
    }

    public static boolean hasPlane(int packed, Plane plane) {
        return (packed & plane.bit()) != 0;
    }

    public static int floorLike(int packed) {
        return floorLikeCount(packed);
    }

    public static int walls(int packed) {
        return wallCount(packed);
    }

    public static int coverageByte(int packed) {
        return (packed >>> COVERAGE_SHIFT) & 0xFF;
    }

    public static int clearanceByte(int packed) {
        return (packed >>> CLEARANCE_SHIFT) & 0xFF;
    }

    public static double coverage(int packed) {
        return coverageByte(packed) / 255.0;
    }

    public static double clearance(int packed) {
        return clearanceByte(packed) / 255.0;
    }

    public static boolean portBlocked(int packed) {
        return (packed & PORT_BIT) != 0;
    }

    public static double frontWeight(double coverage, double clearance) {
        return clamp01(coverage) * clamp01(clearance);
    }

    public static double frontWeight(int packed) {
        return measured(packed) ? frontWeight(coverage(packed), clearance(packed)) : 0.0;
    }

    static double clamp01(double value) {
        if (Double.isNaN(value) || value <= 0.0) return 0.0;
        return Math.min(1.0, value);
    }

    private static int toByte(double value) {
        return (int) Math.round(clamp01(value) * 255.0);
    }
}
