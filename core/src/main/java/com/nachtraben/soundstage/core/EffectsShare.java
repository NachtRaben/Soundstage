package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.dsp.Biquad;

// The effects channel's share of what a speaker on the LFE channel plays below the channel's band, over a window of
// about ten seconds on the decode path: the +10 dB films expect lifts only this share, never the whole low end.
public final class EffectsShare {
    private static final double RATE = 48000.0;

    private final double windowSeconds;
    private final Biquad bedLowPass;
    private double bedPower;
    private double effectsPower;
    private volatile float share;

    public EffectsShare(double windowSeconds, double bandHz) {
        this.windowSeconds = windowSeconds;
        this.bedLowPass = Biquad.lowPass(RATE, bandHz, Biquad.BUTTERWORTH_Q);
    }

    // One decoded frame of six interleaved channels; nothing is allocated.
    public void observe(short[] six, int samples) {
        if (samples <= 0) return;
        double bed = 0.0;
        double effects = 0.0;
        for (int i = 0; i < samples; i++) {
            int at = i * SurroundDownmix.CHANNELS;
            double low = bedLowPass.process(SurroundDownmix.lfeBed(six, at));
            double lfe = six[at + 3];
            bed += low * low;
            effects += lfe * lfe;
        }
        double weight = 1.0 - Math.exp(-samples / (RATE * windowSeconds));
        bedPower += weight * (bed / samples - bedPower);
        effectsPower += weight * (effects / samples - effectsPower);
        double total = bedPower + effectsPower;
        share = total > 0.0 ? (float) (effectsPower / total) : 0.0f;
    }

    // A stereo programme has no effects channel.
    public void reset() {
        bedLowPass.reset();
        bedPower = 0.0;
        effectsPower = 0.0;
        share = 0.0f;
    }

    // 0 to 1, read from any thread.
    public float share() {
        return share;
    }
}
