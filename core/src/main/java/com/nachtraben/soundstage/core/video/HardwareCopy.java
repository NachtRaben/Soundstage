package com.nachtraben.soundstage.core.video;

public final class HardwareCopy {
    public static final int ABOVE_LINES = 1080;

    private HardwareCopy() {}

    // A picture of more lines than a 1080 line one is copied only by graphics hardware, and not at all without it.
    public static boolean needsHardware(int lines) {
        return lines > ABOVE_LINES;
    }

}
