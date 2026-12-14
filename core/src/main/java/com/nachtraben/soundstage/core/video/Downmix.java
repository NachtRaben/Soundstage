package com.nachtraben.soundstage.core.video;

import java.nio.ShortBuffer;

// Many channels to two, and to 5.1 for the surround tap, in the decoder's WAV order, by each count's usual layout,
// as ffmpeg's mixes do.
public final class Downmix {

    private static final float SIDE = 0.7071f;

    private static final int[] NONE = {};

    // Where each channel of a count's usual layout sits after the front pair; -1 where it has none. The surrounds
    // are pairs, the first nearest the sides.
    private record Layout(int centre, int lfe, int[] lefts, int[] rights, int back) {
        int surrounds() {
            return lefts.length + (back >= 0 ? 1 : 0);
        }
    }

    private static final Layout[] LAYOUTS = {
            null, null, null,
            new Layout(2, -1, NONE, NONE, -1),
            // Quad: the back pair, no centre.
            new Layout(-1, -1, new int[] {2}, new int[] {3}, -1),
            new Layout(2, -1, new int[] {3}, new int[] {4}, -1),
            new Layout(2, 3, new int[] {4}, new int[] {5}, -1),
            // 6.1: the back centre, then the side pair.
            new Layout(2, 3, new int[] {5}, new int[] {6}, 4),
            // 7.1: the back pair, then the side pair.
            new Layout(2, 3, new int[] {6, 4}, new int[] {7, 5}, -1)
    };

    private Downmix() {
    }

    private static Layout layout(int channels) {
        return LAYOUTS[Math.max(3, Math.min(LAYOUTS.length - 1, channels))];
    }

    // Reads every whole frame left in the buffer; returns the frames written into stereo.
    public static int toStereo(ShortBuffer in, int channels, short[] stereo) {
        int frames = Math.min(in.remaining() / channels, stereo.length / 2);
        int base = in.position();
        Layout layout = layout(channels);
        float scale = 1f / (1f + (layout.centre() >= 0 ? SIDE : 0f) + SIDE * layout.surrounds());
        for (int f = 0; f < frames; f++) {
            int at = base + f * channels;
            float shared = (layout.centre() >= 0 ? SIDE * in.get(at + layout.centre()) : 0f)
                    + (layout.back() >= 0 ? SIDE * in.get(at + layout.back()) : 0f);
            float left = in.get(at) + shared;
            float right = in.get(at + 1) + shared;
            for (int p = 0; p < layout.lefts().length; p++) {
                left += SIDE * in.get(at + layout.lefts()[p]);
                right += SIDE * in.get(at + layout.rights()[p]);
            }
            stereo[2 * f] = clamp(left * scale);
            stereo[2 * f + 1] = clamp(right * scale);
        }
        return frames;
    }

    // As 5.1 (L, R, C, LFE, the surround pair); a further pair or a back centre joins the surrounds, as in ffmpeg.
    public static void toSix(ShortBuffer in, int channels, short[] six, int frames) {
        int base = in.position();
        Layout layout = layout(channels);
        float scale = layout.surrounds() > 1 ? 1f / (1f + SIDE) : 1f;
        for (int f = 0; f < frames; f++) {
            int at = base + f * channels;
            int to = f * 6;
            float left = 0;
            float right = 0;
            for (int p = 0; p < layout.lefts().length; p++) {
                float weight = p == 0 ? 1f : SIDE;
                left += weight * in.get(at + layout.lefts()[p]);
                right += weight * in.get(at + layout.rights()[p]);
            }
            if (layout.back() >= 0) {
                float back = SIDE * in.get(at + layout.back());
                left += back;
                right += back;
            }
            six[to] = clamp(in.get(at) * scale);
            six[to + 1] = clamp(in.get(at + 1) * scale);
            six[to + 2] = layout.centre() >= 0 ? clamp(in.get(at + layout.centre()) * scale) : 0;
            six[to + 3] = layout.lfe() >= 0 ? clamp(in.get(at + layout.lfe()) * scale) : 0;
            six[to + 4] = clamp(left * scale);
            six[to + 5] = clamp(right * scale);
        }
    }

    private static short clamp(float value) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(value)));
    }
}
