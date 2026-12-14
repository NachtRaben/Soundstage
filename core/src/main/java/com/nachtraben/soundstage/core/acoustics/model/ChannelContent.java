package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.ChannelDownmix;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.SurroundDownmix;

// What each channel mode plays of the source's channels, read from the downmix, and how those correlate per region: a
// stereo pair at its correlation, a film's channels as powers with its front pair at it (the effects channel aside).
public final class ChannelContent {
    public static final int STEREO = 0;
    public static final int CHANNELS = SurroundDownmix.CHANNELS;
    private static final int LAYOUTS = 8;
    private static final int PROGRAMMES = 1 + LAYOUTS;
    private static final int LFE_CHANNEL = 3;
    private static final ChannelMode[] MODES = ChannelMode.values();
    private static final int FILM_FULL_RANGE = 5;

    private final double[] vectors = new double[PROGRAMMES * MODES.length * CHANNELS];
    private final double[] power = new double[PROGRAMMES * CHANNELS];
    private final double[] frontCross = new double[PROGRAMMES * Bands.COUNT];
    private final double[] cross = new double[PROGRAMMES * Bands.COUNT * MODES.length * MODES.length];
    private final double[] selfDb = new double[PROGRAMMES * Bands.COUNT * MODES.length];
    // Per programme, region and mode: its vector through the covariance's Cholesky factor, so two sums' common power
    // is their plain dot product.
    private final double[] whitened = new double[PROGRAMMES * Bands.COUNT * MODES.length * CHANNELS];

    // correlation: left with right per region; filmChannelDb: a film's front left, front right, centre and two
    // surrounds, each its power against the others.
    public ChannelContent(double[] correlation, double[] filmChannelDb) {
        if (filmChannelDb.length != FILM_FULL_RANGE) {
            throw new IllegalArgumentException("a film has " + FILM_FULL_RANGE + " full-range channels");
        }
        for (ChannelMode mode : MODES) {
            vectors[(STEREO * MODES.length + mode.ordinal()) * CHANNELS] = ChannelDownmix.weight(mode, false);
            vectors[(STEREO * MODES.length + mode.ordinal()) * CHANNELS + 1] = ChannelDownmix.weight(mode, true);
        }
        power[STEREO * CHANNELS] = 1.0;
        power[STEREO * CHANNELS + 1] = 1.0;
        for (int layout = 0; layout < LAYOUTS; layout++) {
            int programme = 1 + layout;
            SurroundDownmix.Layout routed = new SurroundDownmix.Layout((layout & 1) != 0, (layout & 2) != 0,
                    (layout & 4) != 0);
            for (ChannelMode mode : MODES) {
                for (int c = 0; c < CHANNELS; c++) {
                    vectors[(programme * MODES.length + mode.ordinal()) * CHANNELS + c] =
                            SurroundDownmix.weight(mode, routed, c);
                }
            }
            for (int c = 0, k = 0; c < CHANNELS; c++) {
                if (c == LFE_CHANNEL) continue;
                power[programme * CHANNELS + c] = Math.pow(10.0, filmChannelDb[k++] / 10.0);
            }
        }
        for (int p = 0; p < PROGRAMMES; p++) {
            double front = Math.sqrt(power[p * CHANNELS] * power[p * CHANNELS + 1]);
            for (int b = 0; b < Bands.COUNT; b++) {
                frontCross[p * Bands.COUNT + b] = correlation[b] * front;
                for (ChannelMode x : MODES) {
                    whiten(p, b, x);
                    double self = product(p, b, vectors, vector(p, x), vectors, vector(p, x));
                    selfDb[(p * Bands.COUNT + b) * MODES.length + x.ordinal()] =
                            self > 1.0e-12 ? 10.0 * Math.log10(self) : Double.NEGATIVE_INFINITY;
                    for (ChannelMode y : MODES) {
                        cross[((p * Bands.COUNT + b) * MODES.length + x.ordinal()) * MODES.length + y.ordinal()] =
                                product(p, b, vectors, vector(p, x), vectors, vector(p, y));
                    }
                }
            }
        }
    }

    // The covariance is diagonal but for the front pair, so its factor is too: v^T C w is then (L^T v).(L^T w).
    private void whiten(int p, int b, ChannelMode x) {
        int v = vector(p, x);
        int at = white(p, b, x);
        double p0 = power[p * CHANNELS];
        double l00 = Math.sqrt(p0);
        double l10 = l00 > 0.0 ? frontCross[p * Bands.COUNT + b] / l00 : 0.0;
        double l11 = Math.sqrt(Math.max(0.0, power[p * CHANNELS + 1] - l10 * l10));
        whitened[at] = l00 * vectors[v] + l10 * vectors[v + 1];
        whitened[at + 1] = l11 * vectors[v + 1];
        for (int c = 2; c < CHANNELS; c++) whitened[at + c] = Math.sqrt(power[p * CHANNELS + c]) * vectors[v + c];
    }

    // Adds the mode's whitened vector times each of a speaker's four band shape terms (from termsAt) and its level on
    // each output into sum, a term's channels CHANNELS apart, left at `at`, right four terms on: powers are then dots.
    public void addWhitenedTerms(int programme, int band, ChannelMode mode, double left, double right,
                                 double[] terms, int termsAt, double[] sum, int at) {
        int v = white(programme, band, mode);
        int n = channels(programme);
        int right0 = at + Regions.TERMS * CHANNELS;
        for (int t = 0; t < Regions.TERMS; t++) {
            double g = terms[termsAt + t];
            if (g == 0.0) continue;
            int to = at + t * CHANNELS;
            int toRight = right0 + t * CHANNELS;
            for (int c = 0; c < n; c++) {
                double x = g * whitened[v + c];
                sum[to + c] += left * x;
                sum[toRight + c] += right * x;
            }
        }
    }

    // A film's programme by which of its centre and surrounds have a speaker of their own.
    public static int film(boolean centre, boolean surroundLeft, boolean surroundRight) {
        return 1 + (centre ? 1 : 0) + (surroundLeft ? 2 : 0) + (surroundRight ? 4 : 0);
    }

    // How many of the source's channels a vector of the programme spans.
    public static int channels(int programme) {
        return programme == STEREO ? 2 : CHANNELS;
    }

    // What one speaker on mode plays of channel.
    public double weight(int programme, ChannelMode mode, int channel) {
        return vectors[vector(programme, mode) + channel];
    }

    // Adds amp times the mode's vector into sum at `at`.
    public void add(int programme, ChannelMode mode, double amp, double[] sum, int at) {
        int v = vector(programme, mode);
        int n = channels(programme);
        for (int c = 0; c < n; c++) sum[at + c] += amp * vectors[v + c];
    }

    // The power two modes share per unit amplitude each: v_a^T C v_b.
    public double cross(int programme, int band, ChannelMode a, ChannelMode b) {
        return cross[((programme * Bands.COUNT + band) * MODES.length + a.ordinal()) * MODES.length + b.ordinal()];
    }

    // A speaker's own share of the programme's power in dB: -infinity for one that plays nothing of it.
    public double selfDb(int programme, int band, ChannelMode mode) {
        return selfDb[(programme * Bands.COUNT + band) * MODES.length + mode.ordinal()];
    }

    // The common power of two summed vectors: v^T C w.
    public double product(int programme, int band, double[] v, int vAt, double[] w, int wAt) {
        int n = channels(programme);
        int powers = programme * CHANNELS;
        double sum = frontCross[programme * Bands.COUNT + band] * (v[vAt] * w[wAt + 1] + v[vAt + 1] * w[wAt]);
        for (int c = 0; c < n; c++) sum += power[powers + c] * v[vAt + c] * w[wAt + c];
        return sum;
    }

    // A stereo sum's power at no correlation: what each channel carries alone.
    public static double stereoAlone(double[] v, int vAt, double[] w, int wAt) {
        return v[vAt] * w[wAt] + v[vAt + 1] * w[wAt + 1];
    }

    // What a stereo sum adds per unit of correlation: left with right.
    public static double stereoTogether(double[] v, int vAt, double[] w, int wAt) {
        return v[vAt] * w[wAt + 1] + v[vAt + 1] * w[wAt];
    }

    // The programme's left/right correlation in a region.
    public double correlation(int band) {
        return frontCross[STEREO * Bands.COUNT + band];
    }

    private static int white(int programme, int band, ChannelMode mode) {
        return ((programme * Bands.COUNT + band) * MODES.length + mode.ordinal()) * CHANNELS;
    }

    private static int vector(int programme, ChannelMode mode) {
        return (programme * MODES.length + mode.ordinal()) * CHANNELS;
    }
}
