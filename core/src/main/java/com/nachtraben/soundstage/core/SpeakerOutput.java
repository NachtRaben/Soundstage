package com.nachtraben.soundstage.core;

public final class SpeakerOutput {

    public static final int BYTES_PER_STEREO_SAMPLE = 4;

    private SpeakerOutput() {
    }

    public static float[] renderMono(byte[] stereoPcm, short[] surround, SurroundDownmix.Layout layout,
                                     ChannelMode mode, RenderState state) {
        return renderMono(stereoPcm, surround, null, layout, mode, state);
    }

    public static float[] renderMono(byte[] stereoPcm, short[] surround, short[] mid, SurroundDownmix.Layout layout,
                                     ChannelMode mode, RenderState state) {
        int samples = stereoPcm.length / BYTES_PER_STEREO_SAMPLE;
        double[] work = state.scratch(samples);
        mixInto(work, samples, stereoPcm, surround, mid, layout, mode);
        state.dsp().process(work, samples);
        return toFloat(work, samples);
    }

    // Unlimited and unrounded: a sum over full scale is left to the game's own output limiter.
    private static float[] toFloat(double[] work, int samples) {
        float[] out = new float[samples];
        for (int i = 0; i < samples; i++) out[i] = (float) (work[i] / PcmHandoff.STEPS_PER_UNIT);
        return out;
    }

    // One side of the stereo frame as it is, with no filter or limiter; reuses the array when its length fits.
    public static float[] side(byte[] stereoPcm, boolean right, float[] reuse) {
        int samples = stereoPcm.length / BYTES_PER_STEREO_SAMPLE;
        float[] out = reuse != null && reuse.length == samples ? reuse : new float[samples];
        for (int i = 0; i < samples; i++) {
            out[i] = littleEndian(stereoPcm, i * 2 + (right ? 1 : 0)) / PcmHandoff.STEPS_PER_UNIT;
        }
        return out;
    }

    private static short littleEndian(byte[] pcm, int index) {
        return (short) ((pcm[index * 2 + 1] << 8) | (pcm[index * 2] & 0xFF));
    }

    private static void mixInto(double[] work, int samples, byte[] stereoPcm, short[] surround, short[] mid,
                                SurroundDownmix.Layout layout, ChannelMode mode) {
        if (surround != null && surround.length >= samples * SurroundDownmix.CHANNELS) {
            for (int i = 0; i < samples; i++) {
                work[i] = SurroundDownmix.mix(surround, i * SurroundDownmix.CHANNELS, mode, layout);
            }
            return;
        }
        if (mid != null && mid.length >= samples) {
            for (int i = 0; i < samples; i++) {
                work[i] = ChannelDownmix.mix(littleEndian(stereoPcm, i * 2), littleEndian(stereoPcm, i * 2 + 1),
                        mid[i], mode);
            }
        } else {
            for (int i = 0; i < samples; i++) {
                work[i] = ChannelDownmix.mix(littleEndian(stereoPcm, i * 2), littleEndian(stereoPcm, i * 2 + 1),
                        mode);
            }
        }
    }

    public static float safeGain(float gain) {
        return Float.isFinite(gain) ? Math.max(0.0f, Math.min(1.0f, gain)) : 0.0f;
    }
}
