package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.ChannelMode;

import java.util.Arrays;

// How members add up at the listener, per ear: each speaker's amplitude on its channel mode's vector of the programme's
// channels, the vectors summed, and the power the programme's covariance gives that sum (ChannelContent).
public final class SystemLevel {
    private static final int CHANNELS = ChannelContent.CHANNELS;
    // A group's sums in sumPannedPowers: per output, each band shape term's whitened channels, then whether any of its
    // members' shapes has a slope.
    private static final int TERMS = Regions.TERMS;
    private static final int OUTPUT = TERMS * CHANNELS;
    private static final int SLOPED = 2 * OUTPUT;
    public static final int GROUP = SLOPED + 1;

    // A speaker's delay is counted in frames of the 48 kHz stream.
    private static final double FRAMES_PER_SECOND = 48000.0;

    private final SoundEngine engine;
    private final SpeakerLevel levels;
    private final ChannelContent content;
    private final Propagation propagation;
    private final Coupling coupling;
    private final double metresPerFrame;

    public SystemLevel(SoundEngine engine, SpeakerLevel levels, ChannelContent content,
                       Propagation propagation, double soundSpeed, Coupling coupling) {
        this.engine = engine;
        this.coupling = coupling;
        this.levels = levels;
        this.content = content;
        this.propagation = propagation;
        this.metresPerFrame = soundSpeed / FRAMES_PER_SECOND;
    }

    // How far sound travels in a delay of that many frames.
    public double delayMetres(int delayFrames) {
        return delayFrames * metresPerFrame;
    }

    public ChannelContent content() {
        return content;
    }

    public Coupling coupling() {
        return coupling;
    }

    // The system's level at one block in a band, as if every member stood together: speakers in step within a
    // channel add as amplitudes, channels add as power. NaN where nothing plays in that band.
    public double l1Db(Part[][] channels, int band, double masterDb) {
        double power = 0.0;
        boolean any = false;
        for (Part[] channel : channels) {
            double amp = 0.0;
            for (Part p : channel) {
                double l = levels.programmeDb(p, band, masterDb);
                if (Double.isNaN(l) || l == Double.NEGATIVE_INFINITY) continue;
                amp += p.count() * Math.pow(10.0, l / 20.0);
                any = true;
            }
            power += amp * amp;
        }
        return any && power > 0.0 ? 10.0 * Math.log10(power) : Double.NaN;
    }

    public void l1Db(Part[][] channels, double masterDb, double[] out) {
        for (int b = 0; b < Bands.COUNT; b++) out[b] = l1Db(channels, b, masterDb);
    }

    // One band at the listener: amplitudes add within a group, powers across groups. groupOf numbers each member's
    // group from 0 below count; scratch holds count values. -infinity when nothing sounds.
    public static double sumDb(double[] levelsDb, int[] groupOf, int count, double[] scratch) {
        Arrays.fill(scratch, 0, count, 0.0);
        for (int i = 0; i < count; i++) {
            double l = levelsDb[i];
            if (Double.isNaN(l) || l == Double.NEGATIVE_INFINITY) continue;
            scratch[groupOf[i]] += Math.pow(10.0, l / 20.0);
        }
        double power = 0.0;
        for (int g = 0; g < count; g++) power += scratch[g] * scratch[g];
        return power > 0.0 ? 10.0 * Math.log10(power) : Double.NEGATIVE_INFINITY;
    }

    // Per output as the engine adds the members sample by sample, at amplitudes ampL and ampR with band shape terms:
    // one chain and delay's members summed first, then each two groups by their shape moments. scratch: GROUP a group.
    public void sumPannedPowers(double[] ampL, double[] ampR, int ampAt, ChannelMode[] modes, double[] shapes,
                                int[] groupOf, int[] groupChain, double[] groupDelayM, int groups, ChainPairs pairs,
                                int count, int band, int programme, double[] scratch, double[] outPowLR) {
        Arrays.fill(scratch, 0, GROUP * groups, 0.0);
        for (int i = 0; i < count; i++) {
            double l = ampL[ampAt + i];
            double r = ampR[ampAt + i];
            if (l == 0.0 && r == 0.0) continue;
            int at = groupOf[i] * GROUP;
            content.addWhitenedTerms(programme, band, modes[i], l, r, shapes, TERMS * i, scratch, at);
            if (shapes[TERMS * i + 2] != 0.0 || shapes[TERMS * i + 3] != 0.0) scratch[at + SLOPED] = 1.0;
        }
        int n = ChannelContent.channels(programme);
        int o = band * GroupCoherence.MOMENTS;
        outPowLR[0] = 0.0;
        outPowLR[1] = 0.0;
        for (int g = 0; g < groups; g++) {
            for (int h = g; h < groups; h++) {
                double[] m = pairs.moments(groupChain[g], groupChain[h], groupDelayM[g] - groupDelayM[h]);
                pairPowers(scratch, g * GROUP, h * GROUP, m, o, n, h == g ? 1.0 : 2.0, outPowLR);
            }
        }
    }

    // Adds, on each output, Re of the sum over k and l of moment k + l times group v's term k against group w's term l,
    // conjugated: a group's terms' channels lie at a's real and imaginary parts, then b's, CHANNELS apart, per output.
    private static void pairPowers(double[] s, int v, int w, double[] m, int o, int n, double times, double[] out) {
        if (s[v + SLOPED] == 0.0 && s[w + SLOPED] == 0.0) {
            levelPowers(s, v, w, m, o, n, times, out);
            return;
        }
        for (int side = 0; side < 2; side++) {
            int vs = v + side * OUTPUT;
            int ws = w + side * OUTPUT;
            double x00r = 0.0;
            double x00i = 0.0;
            double x01r = 0.0;
            double x01i = 0.0;
            double x11r = 0.0;
            double x11i = 0.0;
            for (int c = 0; c < n; c++) {
                double v0r = s[vs + c];
                double v0i = s[vs + CHANNELS + c];
                double v1r = s[vs + 2 * CHANNELS + c];
                double v1i = s[vs + 3 * CHANNELS + c];
                double w0r = s[ws + c];
                double w0i = s[ws + CHANNELS + c];
                double w1r = s[ws + 2 * CHANNELS + c];
                double w1i = s[ws + 3 * CHANNELS + c];
                x00r += v0r * w0r + v0i * w0i;
                x00i += v0i * w0r - v0r * w0i;
                x01r += v0r * w1r + v0i * w1i + v1r * w0r + v1i * w0i;
                x01i += v0i * w1r - v0r * w1i + v1i * w0r - v1r * w0i;
                x11r += v1r * w1r + v1i * w1i;
                x11i += v1i * w1r - v1r * w1i;
            }
            out[side] += times * (m[o] * x00r - m[o + 1] * x00i + m[o + 2] * x01r - m[o + 3] * x01i
                    + m[o + 4] * x11r - m[o + 5] * x11i);
        }
    }

    // pairPowers where neither group has a slope, whose terms are then nothing.
    private static void levelPowers(double[] s, int v, int w, double[] m, int o, int n, double times, double[] out) {
        for (int side = 0; side < 2; side++) {
            int vs = v + side * OUTPUT;
            int ws = w + side * OUTPUT;
            double x00r = 0.0;
            double x00i = 0.0;
            for (int c = 0; c < n; c++) {
                double v0r = s[vs + c];
                double v0i = s[vs + CHANNELS + c];
                double w0r = s[ws + c];
                double w0i = s[ws + CHANNELS + c];
                x00r += v0r * w0r + v0i * w0i;
                x00i += v0i * w0r - v0r * w0i;
            }
            out[side] += times * (m[o] * x00r - m[o + 1] * x00i);
        }
    }

    // Per ear: the left channel's power share, the right's, and their correlated term (EAR_TERMS values).
    public static final int EAR_TERMS = 6;

    // The louder ear, each member by its mode's ear weight, for a stereo source at the louder end of its correlation's
    // range, so a track of any correlation is heard; minus infinity when silent. scratch holds 18 values.
    public double sumEarDb(double[] levelsDb, ChannelMode[] modes, int count, int band, double[] scratch) {
        return sumEarDb(levelsDb, modes, count, band, scratch, scratch, 2 * CHANNELS);
    }

    // The same, its ear terms also written to terms at termsAt, so a level can be read again for other channel powers.
    public double sumEarDb(double[] levelsDb, ChannelMode[] modes, int count, int band, double[] scratch,
                           double[] terms, int termsAt) {
        Arrays.fill(scratch, 0, 2 * CHANNELS, 0.0);
        for (int i = 0; i < count; i++) {
            double l = levelsDb[i];
            if (Double.isNaN(l) || l == Double.NEGATIVE_INFINITY) continue;
            double amp = Math.pow(10.0, l / 20.0);
            content.add(ChannelContent.STEREO, modes[i], engine.leftWeight(modes[i]) * amp, scratch, 0);
            content.add(ChannelContent.STEREO, modes[i], engine.rightWeight(modes[i]) * amp, scratch, CHANNELS);
        }
        double correlation = content.correlation(band);
        for (int ear = 0; ear < 2; ear++) {
            int at = ear * CHANNELS;
            int to = termsAt + ear * 3;
            terms[to] = scratch[at] * scratch[at];
            terms[to + 1] = scratch[at + 1] * scratch[at + 1];
            terms[to + 2] = correlation * ChannelContent.stereoTogether(scratch, at, scratch, at);
        }
        return earDb(terms, termsAt, 1.0, 1.0);
    }

    // The louder ear from ear terms, with the left and right channels at these powers against the programme's own.
    public static double earDb(double[] terms, int at, double leftPower, double rightPower) {
        double both = Math.sqrt(leftPower * rightPower);
        double best = 0.0;
        for (int to = at; to < at + EAR_TERMS; to += 3) {
            double pair = terms[to] * leftPower + terms[to + 1] * rightPower;
            best = Math.max(best, pair + Math.max(0.0, terms[to + 2] * both));
        }
        return best > 0.0 ? 10.0 * Math.log10(best) : Double.NEGATIVE_INFINITY;
    }

    // One region of a bound at the programme's correlation.
    public void bound(SystemBound into, int band, double[] levelsDb, Part[] parts, Chain[] chains, ChannelMode[] modes,
                      double[] at, int count, double[] amps) {
        bound(into, band, levelsDb, parts, chains, modes, at, count, amps, content.correlation(band));
    }

    // One region of a bound from the members' levels at a metre (at: x, y, z each; amps: count values), per ear for
    // stereo up to that left/right correlation, full-range and subwoofers apart; pairs in step as Coupling allows.
    public void bound(SystemBound into, int band, double[] levelsDb, Part[] parts, Chain[] chains, ChannelMode[] modes,
                      double[] at, int count, double[] amps, double correlation) {
        into.startLosses(band);
        for (int i = 0; i < count; i++) {
            double l = levelsDb[i];
            boolean plays = parts[i] != null && !Double.isNaN(l) && l != Double.NEGATIVE_INFINITY;
            amps[i] = plays ? Math.pow(10.0, l / 20.0) : 0.0;
            if (plays) {
                into.addLoss(band, parts[i].kind().refBand() == 0, chains[i], amps[i] * amps[i],
                        propagation.ground().reachHeight(parts[i]));
            }
        }
        into.finishLosses(band, propagation.ground(), propagation.flatAirDb());
        into.correlation(band, correlation);
        for (int ear = 0; ear < 2; ear++) boundEar(into, band, ear, parts, modes, at, count, amps);
    }

    // Every pair once, itself included: its stereo products alone and with correlation, into its partitions' terms. A
    // bound can't tell hangs apart, so any column within a hang's height adds as one.
    private void boundEar(SystemBound into, int band, int ear, Part[] parts, ChannelMode[] modes, double[] at,
                          int count, double[] amps) {
        double aloneFF = 0.0;
        double aloneFS = 0.0;
        double aloneSS = 0.0;
        double togetherFF = 0.0;
        double togetherFS = 0.0;
        double togetherSS = 0.0;
        for (int i = 0; i < count; i++) {
            if (amps[i] == 0.0) continue;
            KindSpec ki = parts[i].kind();
            boolean subI = ki.refBand() == 0;
            double ui = amps[i] * (ear == 0 ? engine.leftWeight(modes[i]) : engine.rightWeight(modes[i]));
            double li = content.weight(ChannelContent.STEREO, modes[i], 0);
            double ri = content.weight(ChannelContent.STEREO, modes[i], 1);
            for (int j = i; j < count; j++) {
                if (amps[j] == 0.0) continue;
                KindSpec kj = parts[j].kind();
                if (j != i && !coupling.inStep(band, ki, at[3 * i], at[3 * i + 1], at[3 * i + 2], kj, at[3 * j],
                        at[3 * j + 1], at[3 * j + 2], true)) {
                    continue;
                }
                double uj = amps[j] * (ear == 0 ? engine.leftWeight(modes[j]) : engine.rightWeight(modes[j]));
                double lj = content.weight(ChannelContent.STEREO, modes[j], 0);
                double rj = content.weight(ChannelContent.STEREO, modes[j], 1);
                double w = (j == i ? 1.0 : 2.0) * ui * uj;
                double alone = w * (li * lj + ri * rj);
                double together = w * (li * rj + ri * lj);
                boolean subJ = kj.refBand() == 0;
                if (subI != subJ) {
                    aloneFS += 0.5 * alone;
                    togetherFS += 0.5 * together;
                } else if (subI) {
                    aloneSS += alone;
                    togetherSS += together;
                } else {
                    aloneFF += alone;
                    togetherFF += together;
                }
            }
        }
        into.set(band, ear, false, aloneFF, aloneFS, aloneSS);
        into.set(band, ear, true, togetherFF, togetherFS, togetherSS);
    }
}
