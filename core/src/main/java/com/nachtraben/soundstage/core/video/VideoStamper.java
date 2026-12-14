package com.nachtraben.soundstage.core.video;

import java.util.ArrayDeque;

public final class VideoStamper implements RunListener {

    public static final int MAX_HELD = 120;

    public static final int MAX_PRE_ROLL = 600;

    private static final long WRAP = 1L << 33;

    // A coded frame's length as the sound's end is counted: an AAC frame's 1024 samples at 48 kHz.
    static final long FRAME_TICKS = 1024L * 90_000 / 48_000;

    public interface Output {
        void stamped(long ptsMillis, VideoAccessUnit unit);
    }

    private final long startMillis;
    private final Output output;
    private final ArrayDeque<VideoAccessUnit> held = new ArrayDeque<>();
    private int dropped;
    private final ArrayDeque<VideoAccessUnit> preRoll = new ArrayDeque<>();
    private final ArrayDeque<Long> preRollStamps = new ArrayDeque<>();
    private boolean started;

    private boolean anchored;
    private long anchorPts;
    private boolean measuring;
    private long lastPts;
    private long lastTicks;
    private long lastAudioPts;
    private long lastAudioTicks;
    private long audioEndTicks;
    private boolean seekingKeyframe;
    private long delayMillis;

    public VideoStamper(long startMillis, Output output) {
        this.startMillis = startMillis;
        this.output = output;
    }

    @Override
    public void onVideo(VideoAccessUnit unit) {
        if (!anchored) {
            if (held.size() == MAX_HELD) dropOldestGroup();
            if (seekingKeyframe && !unit.keyframe()) {
                dropped++;
                return;
            }
            seekingKeyframe = false;
            held.add(unit);
            return;
        }
        emit(unit);
    }

    @Override
    public void onSoundDelay(long millis) {
        delayMillis = millis;
    }

    @Override
    public void onAudio(long pts90k, int frames) {
        long ticks = anchored ? lastAudioTicks + signed33(pts90k - lastAudioPts) : 0;
        lastAudioPts = pts90k;
        lastAudioTicks = ticks;
        audioEndTicks = Math.max(audioEndTicks, ticks + frames * FRAME_TICKS);
        if (anchored) return;
        anchored = true;
        anchorPts = pts90k;
        while (!held.isEmpty()) {
            emit(held.poll());
        }
    }

    public int dropped() {
        return dropped;
    }

    public boolean heardAudio() {
        return anchored;
    }

    public long audioMillis() {
        return Math.floorDiv(audioEndTicks, 90);
    }

    // The oldest group goes whole, up to the next keyframe; with none held, everything does, as no picture left
    // could be decoded without the keyframe let go.
    private void dropOldestGroup() {
        held.poll();
        dropped++;
        while (!held.isEmpty() && !held.peek().keyframe()) {
            held.poll();
            dropped++;
        }
        seekingKeyframe = held.isEmpty();
    }

    private void emit(VideoAccessUnit unit) {
        long pts = unit.pts90k();
        lastTicks = measuring ? lastTicks + signed33(pts - lastPts) : signed33(pts - anchorPts);
        lastPts = pts;
        measuring = true;
        long stamp = startMillis + delayMillis + Math.floorDiv(lastTicks, 90);
        if (!started) {
            if (stamp < startMillis) {
                if (unit.keyframe()) {
                    dropped += preRoll.size();
                    preRoll.clear();
                    preRollStamps.clear();
                }
                if (unit.keyframe() || !preRoll.isEmpty()) {
                    if (preRoll.size() == MAX_PRE_ROLL) {
                        dropped += preRoll.size();
                        preRoll.clear();
                        preRollStamps.clear();
                        return;
                    }
                    preRoll.add(unit);
                    preRollStamps.add(stamp);
                } else {
                    dropped++;
                }
                return;
            }
            started = true;
            if (unit.keyframe()) {
                dropped += preRoll.size();
            } else {
                while (!preRoll.isEmpty()) send(preRollStamps.poll(), preRoll.poll());
            }
            preRoll.clear();
            preRollStamps.clear();
        }
        send(stamp, unit);
    }

    private void send(long stamp, VideoAccessUnit unit) {
        output.stamped(stamp, unit);
    }

    private static long signed33(long delta) {
        long d = delta & (WRAP - 1);
        return d >= WRAP / 2 ? d - WRAP : d;
    }
}
