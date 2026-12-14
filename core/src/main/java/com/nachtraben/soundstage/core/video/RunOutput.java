package com.nachtraben.soundstage.core.video;

import com.sedmelluq.discord.lavaplayer.format.AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.format.Pcm16AudioDataFormat;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrameBuffer;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrameRebuilder;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioProcessingContext;
import com.sedmelluq.discord.lavaplayer.track.playback.ImmutableAudioFrame;
import com.sedmelluq.discord.lavaplayer.track.playback.MutableAudioFrame;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// Where a run's sound has reached. A client counts the sound, so a pipeline that takes over starts in the frame the
// last one padded at its end, and the two frames are added into one, each silent where the other has sound.
final class RunOutput implements AudioFrameBuffer {
    private static final long NOTHING = Long.MIN_VALUE;
    private final AudioFrameBuffer frames;
    private final AudioProcessingContext context;
    private final boolean bigEndian;
    private long endMillis = NOTHING;
    private long soundEndNanos = NOTHING;
    private boolean ending;
    private AudioFrame held;

    RunOutput(AudioProcessingContext context) {
        AudioDataFormat format = context.outputFormat;
        if (!(format instanceof Pcm16AudioDataFormat)) {
            throw new IllegalArgumentException("a run adds its frames as 16-bit PCM, not " + format.codecName());
        }
        this.bigEndian = Pcm16AudioDataFormat.CODEC_NAME_BE.equals(format.codecName());
        this.frames = context.frameBuffer;
        this.context = new AudioProcessingContext(context.configuration, this, context.playerOptions,
                context.outputFormat);
    }

    // The context every pipeline of the run is built with, so each frame passes here.
    AudioProcessingContext context() {
        return context;
    }

    // Where the next pipeline's frames start: in the frame the last sound ended in, after the run's last frame, or
    // at fromMillis before it has one.
    long frameAt(long fromMillis) {
        if (held != null) return held.getTimecode();
        return endMillis == NOTHING ? fromMillis : endMillis;
    }

    // Where the last sound ended, which the next does not start before; fromNanos before any has.
    long soundEnd(long fromNanos) {
        return soundEndNanos == NOTHING ? fromNanos : soundEndNanos;
    }

    // A pipeline hands on its last frames: the newest is held, for the next sound to be added into.
    void ending() {
        ending = true;
    }

    // The sound that was ending stopped at endNanos; a frame it filled to its end needs nothing added.
    void ended(long endNanos) throws InterruptedException {
        ending = false;
        soundEndNanos = endNanos;
        if (held != null && endNanos >= (held.getTimecode() + held.getFormat().frameDuration()) * 1_000_000L) {
            release();
        }
    }

    // The held frame goes on as it is, at the run's end.
    void release() throws InterruptedException {
        AudioFrame frame = held;
        held = null;
        if (frame != null) pass(frame);
    }

    @Override
    public void consume(AudioFrame frame) throws InterruptedException {
        AudioFrame next = frame;
        if (held != null) {
            AudioFrame last = held;
            held = null;
            if (last.getTimecode() == frame.getTimecode()) {
                next = added(last, frame);
            } else {
                pass(last);
            }
        }
        if (!ending) {
            pass(next);
        } else {
            held = next == frame ? copy(frame) : next;
        }
    }

    private void pass(AudioFrame frame) throws InterruptedException {
        frames.consume(frame);
        endMillis = frame.getTimecode() + frame.getFormat().frameDuration();
    }

    private static AudioFrame copy(AudioFrame frame) {
        byte[] data = new byte[frame.getDataLength()];
        frame.getData(data, 0);
        return new ImmutableAudioFrame(frame.getTimecode(), data, frame.getVolume(), frame.getFormat());
    }

    // The held frame's samples with the other's added: a copy, so it may be changed in place.
    private AudioFrame added(AudioFrame held, AudioFrame other) {
        byte[] into = held.getData();
        byte[] from = other.getData();
        for (int i = 0; i + 1 < Math.min(into.length, from.length); i += 2) {
            int sum = sample(into, i) + sample(from, i);
            short clipped = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sum));
            into[bigEndian ? i : i + 1] = (byte) (clipped >> 8);
            into[bigEndian ? i + 1 : i] = (byte) clipped;
        }
        return held;
    }

    private short sample(byte[] data, int at) {
        int high = data[bigEndian ? at : at + 1], low = data[bigEndian ? at + 1 : at] & 0xff;
        return (short) (high << 8 | low);
    }

    @Override
    public void rebuild(AudioFrameRebuilder rebuilder) {
        frames.rebuild(rebuilder);
    }

    @Override
    public AudioFrame provide() {
        return frames.provide();
    }

    @Override
    public AudioFrame provide(long timeout, TimeUnit unit)
            throws TimeoutException, InterruptedException {
        return frames.provide(timeout, unit);
    }

    @Override
    public boolean provide(MutableAudioFrame target) {
        return frames.provide(target);
    }

    @Override
    public boolean provide(MutableAudioFrame target, long timeout,
                           TimeUnit unit)
            throws TimeoutException, InterruptedException {
        return frames.provide(target, timeout, unit);
    }

    @Override
    public int getRemainingCapacity() {
        return frames.getRemainingCapacity();
    }

    @Override
    public int getFullCapacity() {
        return frames.getFullCapacity();
    }

    @Override
    public void waitForTermination() throws InterruptedException {
        frames.waitForTermination();
    }

    @Override
    public void setTerminateOnEmpty() {
        frames.setTerminateOnEmpty();
    }

    @Override
    public void setClearOnInsert() {
        frames.setClearOnInsert();
    }

    @Override
    public boolean hasClearOnInsert() {
        return frames.hasClearOnInsert();
    }

    @Override
    public void clear() {
        frames.clear();
    }

    @Override
    public void lockBuffer() {
        frames.lockBuffer();
    }

    @Override
    public boolean hasReceivedFrames() {
        return frames.hasReceivedFrames();
    }

    @Override
    public Long getLastInputTimecode() {
        return frames.getLastInputTimecode();
    }
}
