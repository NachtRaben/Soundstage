package com.nachtraben.soundstage.core;

public final class ChannelDownmix {

    // Float literals on purpose: widened to double they keep the exact gains the sound has always had.
    private static final double MID_SURROUND_GAIN = 1.2f;
    private static final double SIDE_SURROUND_GAIN = 0.6f;

    private ChannelDownmix() {
    }

    // The mid comes from a one-channel decode of the same packet, so a band coded with one side inverted survives; the
    // surround modes take what each side holds beyond it, as (L - R) does when the mid is exact.
    static double mix(short left, short right, short mid, ChannelMode mode) {
        return switch (mode) {
            case LEFT -> left;
            case RIGHT -> right;
            case SURROUND_LEFT -> MID_SURROUND_GAIN * (left - mid);
            case SURROUND_RIGHT -> MID_SURROUND_GAIN * (right - mid);
            default -> mid;
        };
    }

    // How much of the left (or right) channel a speaker on the mode plays, as mix() takes it.
    public static double weight(ChannelMode mode, boolean right) {
        return right ? mix((short) 0, (short) 1, mode) : mix((short) 1, (short) 0, mode);
    }

    static double mix(short left, short right, ChannelMode mode) {
        return switch (mode) {
            case LEFT -> left;
            case RIGHT -> right;
            case SURROUND_LEFT -> SIDE_SURROUND_GAIN * (left - right);
            case SURROUND_RIGHT -> SIDE_SURROUND_GAIN * (right - left);
            default -> (left + right) * 0.5;
        };
    }
}
