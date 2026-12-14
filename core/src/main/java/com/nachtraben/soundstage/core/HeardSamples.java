package com.nachtraben.soundstage.core;

import java.util.function.LongFunction;

// The samples a ring of heard 960-sample stereo frames holds around the heard position, for the spectra that draw them.
public final class HeardSamples {
    private HeardSamples() {
    }

    // The last frame of a window of `samples` centred on the heard position: the card's and the page's alike.
    public static long centredEnd(double heard, int samples) {
        return (long) Math.floor(heard) + samples / 2 / AudibleClock.FRAME_SAMPLES;
    }

    // Fills left and right, of one length, up to the end of frame sequence, newest last; false if a frame is missing.
    public static boolean stereo(float[] left, float[] right, long sequence, LongFunction<byte[]> ring) {
        int n = left.length;
        int filled = 0;
        long oldest = sequence - (n / AudibleClock.FRAME_SAMPLES + 2);
        for (long seq = sequence; filled < n && seq > oldest; seq--) {
            byte[] pcm = ring.apply(seq);
            if (pcm == null) return false;
            for (int i = pcm.length / 4 - 1; i >= 0 && filled < n; i--) {
                int at = n - 1 - filled;
                left[at] = sample(pcm, i * 4) / 32768f;
                right[at] = sample(pcm, i * 4 + 2) / 32768f;
                filled++;
            }
        }
        return filled == n;
    }

    private static short sample(byte[] pcm, int at) {
        return (short) ((pcm[at] & 0xFF) | (pcm[at + 1] << 8));
    }
}
