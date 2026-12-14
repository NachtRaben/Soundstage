package com.nachtraben.soundstage.core;

public final class PackedLight {

    private static final int LEVEL = 16;
    private static final int BRIGHTEST = 15 * LEVEL;

    private PackedLight() {
    }

    // Block light in the low half and sky light in the high half, each rounded to a whole level of 16.
    public static int whole(int packed) {
        return level(packed & 0xFFFF) | level(packed >>> 16) << 16;
    }

    private static int level(int part) {
        return Math.min(BRIGHTEST, (part + LEVEL / 2) / LEVEL * LEVEL);
    }
}
