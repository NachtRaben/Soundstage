package com.nachtraben.soundstage.core;


public final class Mastering {

    public static final int MAX_VOLUME = 200;

    private final VolumeBoost.Limiter limiter = new VolumeBoost.Limiter();
    private LoudnessLeveller leveller;
    private byte[] bigEndian = new byte[0];

    public void reset() {
        limiter.reset();
        leveller = null;
    }

    // Above 100% the master drives the stream into the limiter, which holds every peak under full scale; Levelling
    // shares the same limiter.
    public double[] gains(byte[] bigEndianStereo, short[] six, int volume, boolean levelling) {
        double drive = VolumeBoost.extraGainFor(volume);
        if (!levelling) leveller = null;
        if (!levelling && drive == 1.0) {
            limiter.reset();
            return null;
        }
        double[] levels = null;
        if (levelling) {
            if (leveller == null) leveller = new LoudnessLeveller();
            levels = leveller.gains(bigEndianStereo, VolumeBoost.lavaPlayerGain(volume));
        }
        return limiter.gains(bigEndianStereo, six, drive, levels);
    }

    // What the stream plays over 100% between its peaks, in PlayedLevel's steps: 0 until the limiter has run a second.
    public int playedSteps() {
        return limiter.playedSteps();
    }

    public static short lavaPlayerVolume(int sample, int volume) {
        int lava = Math.max(0, Math.min(volume, 100));
        if (lava == 100) return (short) sample;
        if (lava == 0) return 0;
        int multiplier = VolumeBoost.lavaPlayerMultiplier(lava);
        return (short) Math.max(-32768, Math.min(32767, sample * multiplier / 10000));
    }

    // Decoded PCM is little-endian; the gain code works on big-endian, LavaPlayer's order on the server.
    // The one-channel decode of the same frame takes the stereo frame's gains, so the sum stays the sum.
    public void master(byte[] littleEndianStereo, short[] mono, int volume, boolean levelling) {
        int volumeClamped = Math.max(0, Math.min(MAX_VOLUME, volume));
        int count = littleEndianStereo.length / 2;
        if (bigEndian.length != count * 2) bigEndian = new byte[count * 2];
        for (int i = 0; i < count; i++) {
            int at = i * 2;
            short sample = (short) ((littleEndianStereo[at + 1] << 8) | (littleEndianStereo[at] & 0xFF));
            VolumeBoost.write(bigEndian, at, lavaPlayerVolume(sample, volumeClamped));
        }
        double[] gains = gains(bigEndian, null, volumeClamped, levelling);
        if (gains != null) VolumeBoost.apply(bigEndian, gains);
        if (mono != null) {
            for (int i = 0; i < mono.length; i++) {
                short s = lavaPlayerVolume(mono[i], volumeClamped);
                mono[i] = gains != null && i < gains.length ? VolumeBoost.scaled(s, gains[i]) : s;
            }
        }
        for (int i = 0; i < count; i++) {
            int at = i * 2;
            littleEndianStereo[at] = bigEndian[at + 1];
            littleEndianStereo[at + 1] = bigEndian[at];
        }
    }
}
