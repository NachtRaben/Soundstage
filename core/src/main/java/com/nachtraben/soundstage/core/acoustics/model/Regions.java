package com.nachtraben.soundstage.core.acoustics.model;

import java.util.Arrays;

// The four regions' centre frequencies and the five edges between and around them; the inner edges are the shelf
// corners of the stream's band shape.
public final class Regions {
    // Points per region at which a response is averaged: the midpoints of equal steps in log frequency.
    public static final int GRID = 32;
    // A response over a region as a + b u (place), each complex: four values.
    public static final int TERMS = 4;
    private final double[] centreHz;
    private final double[] edgeHz;
    private final double[] gridHz = new double[Bands.COUNT * GRID];

    public Regions(double[] centreHz, double[] edgeHz) {
        if (centreHz.length != Bands.COUNT || edgeHz.length != Bands.COUNT + 1) {
            throw new IllegalArgumentException("regions need " + Bands.COUNT + " centres and " + (Bands.COUNT + 1)
                    + " edges");
        }
        this.centreHz = centreHz.clone();
        this.edgeHz = edgeHz.clone();
        for (int b = 0; b < Bands.COUNT; b++) {
            double lo = Math.log(edgeHz[b]);
            double hi = Math.log(edgeHz[b + 1]);
            for (int i = 0; i < GRID; i++) gridHz[b * GRID + i] = Math.exp(lo + (hi - lo) * (i + 0.5) / GRID);
        }
    }

    // Where grid point i lies across its region, in log frequency: -1 at the first point to 1 at the last.
    public static double place(int i) {
        return (2.0 * i - (GRID - 1)) / (GRID - 1);
    }

    // The frequency of grid point i of a region.
    public double gridHz(int band, int i) {
        return gridHz[band * GRID + i];
    }

    // Whether the other regions have the same five edges, so a filter built for one serves the other.
    public boolean sameEdges(Regions other) {
        return Arrays.equals(edgeHz, other.edgeHz);
    }

    public double centreHz(int band) {
        return centreHz[band];
    }

    public double[] centresHz() {
        return centreHz.clone();
    }

    public double lowEdgeHz(int band) {
        return edgeHz[band];
    }

    public double highEdgeHz(int band) {
        return edgeHz[band + 1];
    }

    // The corner between region k and region k + 1.
    public double cornerHz(int k) {
        return edgeHz[k + 1];
    }
}
