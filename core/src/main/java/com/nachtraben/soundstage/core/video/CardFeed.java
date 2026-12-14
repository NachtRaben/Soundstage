package com.nachtraben.soundstage.core.video;

import com.nachtraben.soundstage.core.AudibleClock;
import com.nachtraben.soundstage.core.HeardSamples;
import com.nachtraben.soundstage.core.SpectrumAnalyser;
import com.nachtraben.soundstage.core.dsp.Biquad;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.function.LongFunction;

// What a now-playing card hands its scene each step, from the sound heard: bars, a finer spectrum if asked, the bass's
// beat and glow, the treble, and the last samples of each channel. A step that hears nothing brings all of it to rest.
public final class CardFeed {
    public static final int RATE = 48_000;
    private static final double[] NO_SPECTRUM = new double[0];
    private static final int BASS_WINDOW = 2048;

    private final SpectrumAnalyser analyser;
    private final float[] windowLeft = new float[SpectrumAnalyser.FFT_SIZE];
    private final float[] windowRight = new float[SpectrumAnalyser.FFT_SIZE];
    // The bars last heard, kept for steps that hear nothing new, and the copy each step hands on.
    private final double[] keptBars;
    private final double[] stepBars;
    private SpectrumAnalyser.Bands finer;
    private double[] spectrum = NO_SPECTRUM;
    private final BeatTracker beats = new BeatTracker();
    private final double[] bassWindow = new double[BASS_WINDOW];
    private final Biquad bassLowPass = Biquad.lowPass(RATE, 150, Biquad.BUTTERWORTH_Q);
    private final Biquad bassLowPassAgain = Biquad.lowPass(RATE, 150, Biquad.BUTTERWORTH_Q);
    private double slowTreble = 1e-9;
    private double treble;
    private final float[] left;
    private final float[] right;

    public CardFeed(int bars, int waveSamples) {
        analyser = new SpectrumAnalyser(RATE, bars);
        keptBars = new double[bars];
        stepBars = new double[bars];
        left = new float[waveSamples];
        right = new float[waveSamples];
    }

    // The scene's own finer bands, from the same transform; 0 for none.
    public void spectrumBands(int count) {
        if (count == (finer == null ? 0 : finer.count())) return;
        finer = count == 0 ? null : analyser.bands(count);
        spectrum = finer == null ? NO_SPECTRUM : finer.rest();
    }

    // Reads the analysis window centred on the heard position; false when the ring lacks a frame of it.
    public boolean window(double heard, LongFunction<byte[]> ring) {
        return HeardSamples.stereo(windowLeft, windowRight, HeardSamples.centredEnd(heard, windowLeft.length), ring);
    }

    // The analysis window to write a made-up sound into, as one channel heard on both sides.
    public float[] sampleWindow() {
        return windowLeft;
    }

    // A step that heard the window now held: the bars, the spectrum and the features move with it.
    public void heard(double dt, double nowSeconds) {
        listen(dt, nowSeconds);
        System.arraycopy(analyser.update(windowLeft, windowRight, dt), 0, keptBars, 0, keptBars.length);
        if (finer != null) spectrum = finer.measure(dt);
    }

    // The made-up sound in sampleWindow, heard in both channels, with scopes drawn from it.
    public void heardSample(double dt, double nowSeconds) {
        System.arraycopy(windowLeft, 0, windowRight, 0, windowRight.length);
        heard(dt, nowSeconds);
        int n = left.length;
        for (int i = 0; i < n; i++) {
            left[i] = windowLeft[windowLeft.length - n + i];
            right[i] = windowLeft[windowLeft.length - n - 12 + i];
        }
    }

    // A step that heard nothing: no bars or spectrum, silent scopes, and the features falling back to rest.
    public void silence(double dt) {
        Arrays.fill(keptBars, 0);
        if (finer != null) spectrum = finer.rest();
        beats.rest(dt);
        treble = 0;
        quietScopes();
    }

    // Fills the scopes with the samples ending exactly at the heard position; false, and silent, if a frame is missing.
    public boolean scopes(double heard, LongFunction<byte[]> ring) {
        long sequence = (long) Math.floor(heard);
        double within = heard - sequence;
        int filled = 0, n = left.length;
        for (long seq = sequence; filled < n && seq > sequence - (n / AudibleClock.FRAME_SAMPLES + 3); seq--) {
            byte[] pcm = ring.apply(seq);
            if (pcm == null) break;
            ShortBuffer stereo = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int frames = stereo.remaining() / 2;
            int last = seq == sequence ? (int) Math.min(frames, Math.round(within * frames)) : frames;
            for (int i = last - 1; i >= 0 && filled < n; i--) {
                left[n - 1 - filled] = stereo.get(i * 2) / 32768f;
                right[n - 1 - filled] = stereo.get(i * 2 + 1) / 32768f;
                filled++;
            }
        }
        if (filled == n) return true;
        quietScopes();
        return false;
    }

    public void quietScopes() {
        Arrays.fill(left, 0);
        Arrays.fill(right, 0);
    }

    // A scene reads its own copy, so one that writes into it cannot change the bars kept.
    public double[] bars() {
        System.arraycopy(keptBars, 0, stepBars, 0, stepBars.length);
        return stepBars;
    }

    public double[] spectrum() {
        return spectrum;
    }

    public double level() {
        return beats.glow();
    }

    public double onset() {
        return beats.onset();
    }

    public double treble() {
        return treble;
    }

    public double beat() {
        return beats.beat();
    }

    public double beatAt() {
        return beats.beatAt();
    }

    public double bass() {
        return beats.bass();
    }

    public float[] left() {
        return left;
    }

    public float[] right() {
        return right;
    }

    // The bass and treble of the last part of the window, up to its middle, which is the heard position.
    private void listen(double dt, double nowSeconds) {
        int end = windowLeft.length / 2;
        int n = bassWindow.length;
        for (int i = 0; i < n; i++) bassWindow[i] = mono(end - n + i);
        // Each window is filtered from rest, as a pair of new filters would.
        bassLowPass.reset();
        bassLowPass.process(bassWindow, 0, n);
        bassLowPassAgain.reset();
        bassLowPassAgain.process(bassWindow, 0, n);
        double bass = 0;
        for (int i = n / 2; i < n; i++) bass += bassWindow[i] * bassWindow[i];
        beats.update(bass / (n / 2.0), dt, nowSeconds);
        double high = 0;
        for (int i = 1; i < n; i++) {
            double d = mono(end - n + i) - mono(end - n + i - 1);
            high += d * d;
        }
        slowTreble += (high - slowTreble) * (1 - Math.exp(-dt / 1.6));
        treble = Math.min(1, high / Math.max(slowTreble, 1e-12) / 2.2);
    }

    private double mono(int i) {
        return (windowLeft[i] + windowRight[i]) * 0.5;
    }
}
