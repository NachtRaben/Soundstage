package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.Resampling;
import com.sedmelluq.discord.lavaplayer.player.AudioConfiguration.ResamplingQuality;

import java.nio.ShortBuffer;

// A run's own decoded channels folded to 5.1 and written beside its stereo, at the 48 kHz sample the stereo plays them.
public final class SurroundTap implements AutoCloseable {

    private static final int RATE = SurroundBuffer.SAMPLE_RATE;
    private static final int SIX = SurroundBuffer.CHANNELS;

    private final SurroundBuffer buffer;
    private final int generation;
    private long next;
    private short[] six = new short[0];
    private short[] out = new short[0];
    private float[][] floats = new float[SIX][0];
    private final ResamplingQuality quality;
    private final Resampling.Sink sink = this::emit;
    private Resampling resampling;
    private int resamplingRate;
    private boolean closed;

    public SurroundTap(SurroundBuffer buffer, long startMillis, ResamplingQuality quality) {
        this.buffer = buffer;
        this.quality = quality;
        this.generation = buffer.begin(startMillis);
        this.next = startMillis * (RATE / 1000);
    }

    // The next decoded sample plays at atNanos, as the stereo pipeline is told.
    public void start(long atNanos) {
        next = Math.floorDiv(atNanos * RATE + 500_000_000L, 1_000_000_000L);
        if (resampling != null) resampling.reset();
    }

    // Interleaved frames of the decoder's channels in WAV order, from the buffer's position, which is left as it was.
    public void write(ShortBuffer in, int channels, int rate) {
        int frames = in.remaining() / channels;
        if (closed || frames == 0 || channels < SurroundBuffer.CHANNELS - 1) return;
        if (six.length < frames * SIX) six = new short[frames * SIX];
        Downmix.toSix(in, channels, six, frames);
        if (rate == RATE) {
            buffer.write(generation, next, six, frames);
            next += frames;
            return;
        }
        resampled(frames, rate);
    }

    // The same converter at the same quality as the stereo's, so both keep the time they were decoded at.
    private void resampled(int frames, int rate) {
        if (resampling == null || resamplingRate != rate) {
            release();
            resampling = new Resampling(quality, SIX, rate, RATE);
            resamplingRate = rate;
        }
        if (floats[0].length < frames) floats = new float[SIX][frames];
        for (int i = 0; i < frames; i++) {
            for (int c = 0; c < SIX; c++) floats[c][i] = six[i * SIX + c] / 32768f;
        }
        resampling.process(floats, frames, sink);
    }

    private void emit(float[][] samples, int count) {
        if (out.length < count * SIX) out = new short[count * SIX];
        for (int i = 0; i < count; i++) {
            for (int c = 0; c < SIX; c++) {
                out[i * SIX + c] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE,
                        Math.round(samples[c][i] * 32768f)));
            }
        }
        buffer.write(generation, next, out, count);
        next += count;
    }

    private void release() {
        if (resampling != null) resampling.close();
        resampling = null;
    }

    // After close a write is ignored, so no converter is built that nothing would close.
    @Override
    public void close() {
        closed = true;
        release();
    }
}
