package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.acoustics.AirAbsorption;
import com.nachtraben.soundstage.core.dsp.Complex;
import com.nachtraben.soundstage.core.dsp.Crossover;
import com.nachtraben.soundstage.core.dsp.FilterChain;

// One member's whole chain, its kind's filters and the receiver's crossover: its response on the region grid at unit
// region power, which coherence weighs, and its ground rows' shares and air over distance, which weigh its loss.
public final class Chain {
    // What makes two members' chains the same.
    public record Key(KindSpec kind, Part.CrossoverType side, double crossHz, boolean naturalHighPass,
                      boolean characterPeaks) {
        public static Key of(Part p) {
            KindSpec k = p.kind();
            return new Key(k, p.cross(), p.crossHz(), !k.skipsNaturalHighPass(p.cross(), p.crossHz()),
                    p.characterPeaks());
        }
    }

    private final Key key;
    private final int id;
    private final double[] re = new double[Bands.COUNT * Regions.GRID];
    private final double[] im = new double[Bands.COUNT * Regions.GRID];
    private final double[] rowShare = new double[Bands.COUNT * Ground.ROWS];
    private final double[] shares = new double[Bands.COUNT * Regions.GRID];
    private final double[] airDb;
    private final double[] airPower;

    // id orders the chains a planner has met, so each pair of them is tabled once.
    Chain(Key key, int id, Programme programme, Ground ground, AirAbsorption air) {
        this.key = key;
        this.id = id;
        Regions regions = programme.regions();
        double rate = KindResponse.SAMPLE_RATE;
        FilterChain kind = KindResponse.filters(key.kind(), rate, key.naturalHighPass(), key.characterPeaks());
        FilterChain cross = crossover(key, rate);
        double[] gridPower = new double[Bands.COUNT * Regions.GRID];
        for (int b = 0; b < Bands.COUNT; b++) {
            double power = 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                double hz = regions.gridHz(b, i);
                Complex h = kind.response(rate, hz).times(cross.response(rate, hz));
                re[b * Regions.GRID + i] = h.re();
                im[b * Regions.GRID + i] = h.im();
                double p = programme.weight(b, i) * (h.re() * h.re() + h.im() * h.im());
                power += p;
                gridPower[b * Regions.GRID + i] = p;
                rowShare[b * Ground.ROWS + ground.rowOf(b, hz)] += p;
            }
            double scale = power > 0.0 ? Math.sqrt(programme.weightSum(b) / power) : 0.0;
            for (int i = 0; i < Regions.GRID; i++) {
                re[b * Regions.GRID + i] *= scale;
                im[b * Regions.GRID + i] *= scale;
            }
            for (int row = 0; row < Ground.ROWS; row++) {
                rowShare[b * Ground.ROWS + row] = power > 0.0 ? rowShare[b * Ground.ROWS + row] / power : 0.0;
            }
            for (int i = 0; i < Regions.GRID; i++) {
                int at = b * Regions.GRID + i;
                shares[at] = power > 0.0 ? gridPower[at] / power : 1.0 / Regions.GRID;
            }
        }
        airDb = AirLoss.table(gridPower, regions, air);
        airPower = new double[airDb.length];
        for (int k = 0; k < airDb.length; k++) airPower[k] = Math.pow(10.0, -airDb[k] / 10.0);
    }

    // The receiver's Linkwitz-Riley crossover; a subwoofer with none low-passes at its own maximum, as its level does.
    private static FilterChain crossover(Key key, double rate) {
        switch (key.side()) {
            case LOW_PASS:
                return Crossover.lowPass(rate, key.crossHz());
            case HIGH_PASS:
                return Crossover.highPass(rate, key.crossHz());
            default:
                return key.kind().crossoverMaxHz > 0.0 ? Crossover.lowPass(rate, key.kind().crossoverMaxHz)
                        : FilterChain.FLAT;
        }
    }

    public Key key() {
        return key;
    }

    public int id() {
        return id;
    }

    // Each region's ground rows' shares of the chain's power under the programme.
    public double[] rowShares() {
        return rowShare;
    }

    // Each grid point's share of its region's power under the programme, which a band shape's level in the region
    // is averaged by; read by EqShape and never changed.
    public double[] shares() {
        return shares;
    }

    // Each region's air loss over the metres of air (AirLoss), in dB and as the power that arrives.
    public double[] airDb() {
        return airDb;
    }

    double[] airPower() {
        return airPower;
    }

    double re(int band, int i) {
        return re[band * Regions.GRID + i];
    }

    double im(int band, int i) {
        return im[band * Regions.GRID + i];
    }
}
