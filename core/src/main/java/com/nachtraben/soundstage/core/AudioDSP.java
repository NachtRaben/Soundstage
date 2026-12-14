package com.nachtraben.soundstage.core;

import com.nachtraben.soundstage.core.dsp.FilterChain;

public class AudioDSP {
    private FilterChain chain;
    private Object chainKey;

    public synchronized void useChain(Object key, FilterChain replacement) {
        if (key == null) {
            chain = null;
            chainKey = null;
            return;
        }
        if (key.equals(chainKey)) return;
        chainKey = key;
        chain = replacement.copy();
    }

    // In place and unclamped: the render keeps the result as float, unlimited and unrounded.
    public synchronized void process(double[] samples, int count) {
        if (chain != null) chain.process(samples, 0, count);
    }
}
