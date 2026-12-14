package com.nachtraben.soundstage.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// A speaker's float frames as the samples its engine source takes; the stream counts in samples, this in bytes.
public final class PcmHandoff {

    // Float keeps sound over full scale for the mixer; 16-bit, where the device has no float buffers, clips it.
    public static final PcmHandoff FLOAT32 = new PcmHandoff(true);
    public static final PcmHandoff PCM16 = new PcmHandoff(false);

    public static final int MAX_READ_SAMPLES = 5 * AudibleClock.FRAME_SAMPLES;
    // A float frame's full scale is 32768 steps of 16 bits, as OpenAL converts between them.
    public static final float STEPS_PER_UNIT = 32768f;

    private final boolean float32;
    private final int bytesPerSample;

    private PcmHandoff(boolean float32) {
        this.float32 = float32;
        this.bytesPerSample = float32 ? Float.BYTES : Short.BYTES;
    }

    public boolean isFloat32() {
        return float32;
    }

    public int bytesPerSample() {
        return bytesPerSample;
    }

    // OpenAL reads a buffer in the machine's own order.
    public ByteOrder order() {
        return float32 ? ByteOrder.nativeOrder() : ByteOrder.LITTLE_ENDIAN;
    }

    public ByteBuffer newReadBuffer() {
        return ByteBuffer.allocateDirect(MAX_READ_SAMPLES * bytesPerSample).order(order());
    }

    public int readSamples(int askedBytes) {
        int frames = Math.min(askedBytes / bytesPerSample, MAX_READ_SAMPLES) / AudibleClock.FRAME_SAMPLES;
        return Math.max(1, frames) * AudibleClock.FRAME_SAMPLES;
    }

    public ByteBuffer window(ByteBuffer buffer, int askedBytes) {
        return buffer.clear().limit(readSamples(askedBytes) * bytesPerSample);
    }

    public int samples(ByteBuffer pcm) {
        return pcm.remaining() / bytesPerSample;
    }

    public void silence(int samples, ByteBuffer out) {
        if (float32) {
            for (int i = 0; i < samples; i++) out.putFloat(0f);
        } else {
            for (int i = 0; i < samples; i++) out.putShort((short) 0);
        }
    }

    // The frame as rendered: a speaker's trim is its voice's gain, which the engine applies.
    public void write(float[] frame, boolean fadeIn, boolean fadeOut, ByteBuffer out) {
        if (float32) {
            writeFloat(frame, fadeIn, fadeOut, out);
        } else {
            write16(frame, fadeIn, fadeOut, out);
        }
    }

    // Each fade multiplies in double, with nothing rounded to a step.
    private static void writeFloat(float[] frame, boolean fadeIn, boolean fadeOut, ByteBuffer out) {
        int samples = frame.length;
        for (int i = 0; i < samples; i++) {
            double v = frame[i];
            if (fadeIn) v *= i / (double) samples;
            if (fadeOut) v *= 1.0 - (i / (double) samples);
            float f = (float) v;
            // A NaN or infinite sample would spoil the device's whole mix; the compare is false for both.
            out.putFloat(Math.abs(f) <= Float.MAX_VALUE ? f : 0f);
        }
    }

    // The sample rounds to a step in float and each fade in double, as the 16-bit stream always did.
    private static void write16(float[] frame, boolean fadeIn, boolean fadeOut, ByteBuffer out) {
        int samples = frame.length;
        for (int i = 0; i < samples; i++) {
            int v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(frame[i] * STEPS_PER_UNIT)));
            if (fadeIn) v = (int) Math.round(v * (i / (double) samples));
            if (fadeOut) v = (int) Math.round(v * (1.0 - (i / (double) samples)));
            out.putShort((short) v);
        }
    }
}
