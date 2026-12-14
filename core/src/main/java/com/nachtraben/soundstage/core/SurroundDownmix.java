package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;

import java.util.Collection;

public final class SurroundDownmix {

    public static final int CHANNELS = 6;

    static final float FOLD = 0.70710678f;

    // Films record the LFE channel 10 dB down and expect it played back 10 dB up; the model reads the same row. Held
    // apart, so the model may read this class's routing while its own data loads.
    private static final class Lfe {
        static final float IN_BAND_GAIN =
                (float) Math.pow(10.0, AcousticsData.defaults().playback().lfeRoutingDb() / 20.0);
    }

    private SurroundDownmix() {
    }

    public record Layout(boolean centre, boolean surroundLeft, boolean surroundRight) {
        public static final Layout NONE = new Layout(false, false, false);

        public static Layout of(Collection<ChannelMode> modes) {
            return new Layout(modes.contains(ChannelMode.CENTER), modes.contains(ChannelMode.SURROUND_LEFT),
                    modes.contains(ChannelMode.SURROUND_RIGHT));
        }
    }

    static double mix(short[] six, int at, ChannelMode mode, Layout layout) {
        double bed = bed(six, at, mode, layout);
        return mode == ChannelMode.LFE ? bed + Lfe.IN_BAND_GAIN * (double) six[at + 3] : bed;
    }

    // What a speaker on the mode plays of the six channels but the effects channel's own lift.
    private static double bed(short[] six, int at, ChannelMode mode, Layout layout) {
        double fl = six[at], fr = six[at + 1], c = six[at + 2], sl = six[at + 4], sr = six[at + 5];
        return switch (mode) {
            case CENTER -> c;
            case SURROUND_LEFT -> sl;
            case SURROUND_RIGHT -> sr;
            case LEFT -> left(fl, c, sl, layout);
            case RIGHT -> right(fr, c, sr, layout);
            case LFE -> lfeBed(six, at);
            // A mono speaker has no place in the layout, so it plays the whole programme whatever else is linked.
            default -> (left(fl, c, sl, Layout.NONE) + right(fr, c, sr, Layout.NONE)) / 2;
        };
    }

    // How much of one of the six channels a speaker on the mode plays, the effects channel's own lift aside.
    public static double weight(ChannelMode mode, Layout layout, int channel) {
        short[] six = new short[CHANNELS];
        six[channel] = 1;
        return bed(six, 0, mode, layout);
    }

    // What a speaker on the LFE channel plays of the other five: the whole programme folded down.
    static double lfeBed(short[] six, int at) {
        double fl = six[at], fr = six[at + 1], c = six[at + 2], sl = six[at + 4], sr = six[at + 5];
        return (fl + fr) / 2 + FOLD * c + FOLD * (sl + sr) / 2;
    }

    private static double left(double fl, double c, double sl, Layout layout) {
        return fl + (layout.centre() ? 0 : FOLD * c) + (layout.surroundLeft() ? 0 : FOLD * sl);
    }

    private static double right(double fr, double c, double sr, Layout layout) {
        return fr + (layout.centre() ? 0 : FOLD * c) + (layout.surroundRight() ? 0 : FOLD * sr);
    }
}
