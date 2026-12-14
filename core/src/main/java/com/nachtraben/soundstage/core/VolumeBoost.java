package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;

public final class VolumeBoost {

    private static final double FULL_SCALE = 32767.0;

    private VolumeBoost() {
    }

    public static double extraGainFor(int receiverVolume) {
        if (receiverVolume <= 100) return 1.0;
        return receiverVolume / 100.0;
    }

    // LavaPlayer's own volume curve (PcmVolumeProcessor), so the 5.1 sidecar gets the gain the stereo got.
    public static int lavaPlayerMultiplier(int volume) {
        return (int) ((float) Math.tan(volume * 0.0079f) * 10000);
    }

    public static double lavaPlayerGain(int receiverVolume) {
        if (receiverVolume >= 100) return 1.0;
        if (receiverVolume <= 0) return 0.0;
        return lavaPlayerMultiplier(receiverVolume) / 10000.0;
    }

    public static void apply(byte[] bigEndianStereoPcm, double[] gains) {
        int pairs = Math.min(bigEndianStereoPcm.length / 4, gains.length);
        for (int i = 0; i < pairs; i++) {
            int at = i * 4;
            write(bigEndianStereoPcm, at, scaled(read(bigEndianStereoPcm, at), gains[i]));
            write(bigEndianStereoPcm, at + 2, scaled(read(bigEndianStereoPcm, at + 2), gains[i]));
        }
    }

    // One big-endian 16-bit sample, read and written in place so a frame allocates nothing.
    static short read(byte[] bigEndian, int at) {
        return (short) ((bigEndian[at] << 8) | (bigEndian[at + 1] & 0xFF));
    }

    static void write(byte[] bigEndian, int at, short sample) {
        bigEndian[at] = (byte) (sample >> 8);
        bigEndian[at + 1] = (byte) sample;
    }

    public static short scaled(int sample, double gain) {
        long out = Math.round(sample * gain);
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, out));
    }

    public static final class Limiter {
        private final PeakEnvelope envelope = new PeakEnvelope();
        private final PlayedLevel played = new PlayedLevel();
        private double[] gains = new double[0];

        public void reset() {
            envelope.reset();
            played.reset();
        }

        // What the stream plays over 100% between its peaks, in PlayedLevel's steps.
        public int playedSteps() {
            return played.steps();
        }

        public double[] gains(byte[] bigEndianStereo, short[] six, double boost, double[] preGains) {
            int samples = bigEndianStereo.length / 4;
            if (gains.length != samples) gains = new double[samples];
            double ceiling = AcousticsData.current().volume().limiterCeiling();
            double given = 0.0;
            double out = 0.0;
            for (int i = 0; i < samples; i++) {
                int left = read(bigEndianStereo, i * 4);
                int right = read(bigEndianStereo, i * 4 + 2);
                int peak = Math.max(Math.abs(left), Math.abs(right));
                if (six != null && six.length >= (i + 1) * 6) {
                    for (int c = 0; c < 6; c++) peak = Math.max(peak, Math.abs((int) six[i * 6 + c]));
                }
                double pre = preGains == null ? 1.0 : preGains[i];
                double gain = preGains == null ? boost : boost * pre;
                double level = peak / FULL_SCALE * gain;
                double limited = PeakEnvelope.limited(gain, envelope.follow(level), ceiling);
                gains[i] = limited;
                double power = (double) left * left + (double) right * right;
                given += power * pre * pre;
                out += power * limited * limited;
            }
            played.frame(given, out, samples);
            return gains;
        }
    }
}
