package com.nachtraben.soundstage.core.dsp;

public final class FilterChain {

    public static final FilterChain FLAT = new FilterChain();

    private final Biquad[] stages;

    public FilterChain(Biquad... stages) {
        this.stages = stages.clone();
    }

    // Fresh copies of both chains' stages, so the joined chain shares no filter state with either.
    public FilterChain then(FilterChain next) {
        Biquad[] joined = new Biquad[stages.length + next.stages.length];
        for (int i = 0; i < stages.length; i++) joined[i] = stages[i].copy();
        for (int i = 0; i < next.stages.length; i++) joined[stages.length + i] = next.stages[i].copy();
        return new FilterChain(joined);
    }

    public FilterChain copy() {
        Biquad[] copies = new Biquad[stages.length];
        for (int i = 0; i < stages.length; i++) copies[i] = stages[i].copy();
        return new FilterChain(copies);
    }

    public boolean isFlat() {
        return stages.length == 0;
    }

    public void reset() {
        for (Biquad stage : stages) stage.reset();
    }

    public void process(double[] buffer, int offset, int length) {
        for (Biquad stage : stages) stage.process(buffer, offset, length);
    }

    public double process(double in) {
        double out = in;
        for (Biquad stage : stages) out = stage.process(out);
        return out;
    }

    public Complex response(double rate, double freq) {
        Complex total = new Complex(1, 0);
        for (Biquad stage : stages) total = total.times(stage.response(rate, freq));
        return total;
    }
}
