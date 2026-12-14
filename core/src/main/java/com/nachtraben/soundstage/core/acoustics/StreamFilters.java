package com.nachtraben.soundstage.core.acoustics;

import com.nachtraben.soundstage.core.PcmHandoff;

import java.nio.ByteBuffer;

// One stream's band shape and then its air, in one pass over its samples that asks their format once.
public final class StreamFilters {
    private static final double UNIT = PcmHandoff.STEPS_PER_UNIT;

    private final BandEq bands = new BandEq();
    private final AirFilter air = new AirFilter();

    // The sound thread, once per read: the buffer's samples from its position to its limit, in place, so the count and
    // the buffer's position never change.
    public void process(ByteBuffer pcm, PcmHandoff handoff, BandEq.Target target, double extraGain, float metres) {
        int samples = handoff.samples(pcm);
        if (samples == 0) return;
        int pass = bands.begin(pcm, handoff, samples, target, extraGain);
        boolean airing = air.begin(metres);
        if (pass != BandEq.DONE || airing) {
            if (handoff.isFloat32()) {
                floats(pcm, samples, pass, airing);
            } else {
                shorts(pcm, samples, pass, airing);
            }
        }
        bands.end(pass);
        if (airing) {
            air.end();
        } else {
            air.passThrough(pcm, handoff, samples);
        }
    }

    // The band shape's output is rounded as the stream stores it before the air takes it, as when each wrote its own.
    private void floats(ByteBuffer pcm, int samples, int pass, boolean airing) {
        int at = pcm.position();
        for (int i = 0; i < samples; i++, at += Float.BYTES) {
            double x = pcm.getFloat(at);
            if (pass != BandEq.DONE) x = AirFilter.asFloat(bands.step(pass, x));
            if (airing) x = air.step(x);
            pcm.putFloat(at, AirFilter.asFloat(x));
        }
    }

    private void shorts(ByteBuffer pcm, int samples, int pass, boolean airing) {
        int at = pcm.position();
        for (int i = 0; i < samples; i++, at += Short.BYTES) {
            double x = pcm.getShort(at) / UNIT;
            if (pass != BandEq.DONE) x = AirFilter.asShort(bands.step(pass, x)) / UNIT;
            if (airing) x = air.step(x);
            pcm.putShort(at, AirFilter.asShort(x));
        }
    }
}
