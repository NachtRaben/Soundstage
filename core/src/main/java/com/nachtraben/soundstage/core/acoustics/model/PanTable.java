package com.nachtraben.soundstage.core.acoustics.model;

// The engine's gain on each output channel for a source at an azimuth and elevation from the listener's heading, per
// region, as measured through OpenAL Soft: linear between the measured angles, the nearest elevation row beyond them.
public final class PanTable {
    private final double[] azimuths;
    private final double[] elevations;
    // [elevation][band][azimuth]: the channel on the source's side, and the other.
    private final double[][][] near;
    private final double[][][] far;

    // Azimuths ascend from 0 (ahead) to 180 (behind) on the source's side; elevations ascend, up positive.
    public PanTable(double[] azimuths, double[] elevations, double[][][] near, double[][][] far) {
        if (azimuths.length < 2 || azimuths[0] != 0.0 || azimuths[azimuths.length - 1] != 180.0) {
            throw new IllegalArgumentException("the azimuths run from 0 to 180");
        }
        if (elevations.length < 1) throw new IllegalArgumentException("no elevation");
        this.azimuths = azimuths.clone();
        this.elevations = elevations.clone();
        this.near = copy(near, elevations.length, azimuths.length);
        this.far = copy(far, elevations.length, azimuths.length);
    }

    private static double[][][] copy(double[][][] rows, int elevations, int azimuths) {
        if (rows.length != elevations) throw new IllegalArgumentException("one row set per elevation");
        double[][][] out = new double[elevations][Bands.COUNT][];
        for (int e = 0; e < elevations; e++) {
            if (rows[e].length != Bands.COUNT) throw new IllegalArgumentException("one row per region");
            for (int b = 0; b < Bands.COUNT; b++) {
                if (rows[e][b].length != azimuths) throw new IllegalArgumentException("one gain per azimuth");
                out[e][b] = rows[e][b].clone();
            }
        }
        return out;
    }

    // Each region's gain on the left and right channel; azimuth positive to the right, elevation positive up.
    public void gains(double azimuthDeg, double elevationDeg, double[] left, double[] right) {
        double turned = ((azimuthDeg % 360.0) + 540.0) % 360.0 - 180.0;
        boolean toRight = turned > 0.0;
        double a = Math.abs(turned);
        int ai = segment(azimuths, a);
        double at = fraction(azimuths, ai, a);
        int ei = elevations.length == 1 ? 0 : segment(elevations, elevationDeg);
        double et = elevations.length == 1 ? 0.0 : fraction(elevations, ei, elevationDeg);
        int ej = Math.min(ei + 1, elevations.length - 1);
        for (int b = 0; b < Bands.COUNT; b++) {
            double n = bilinear(near, b, ei, ej, et, ai, at);
            double f = bilinear(far, b, ei, ej, et, ai, at);
            left[b] = toRight ? f : n;
            right[b] = toRight ? n : f;
        }
    }

    // The gain on either channel for a source straight ahead at the elevation row nearest level, in a region.
    public double centre(int band) {
        int level = 0;
        for (int e = 1; e < elevations.length; e++) {
            if (Math.abs(elevations[e]) < Math.abs(elevations[level])) level = e;
        }
        return near[level][band][0];
    }

    private static double bilinear(double[][][] t, int b, int ei, int ej, double et, int ai, double at) {
        double low = t[ei][b][ai] + at * (t[ei][b][ai + 1] - t[ei][b][ai]);
        double high = t[ej][b][ai] + at * (t[ej][b][ai + 1] - t[ej][b][ai]);
        return low + et * (high - low);
    }

    // The index of the segment holding x, its lower end; outside the axis, the end segment.
    private static int segment(double[] axis, double x) {
        int i = 0;
        while (i < axis.length - 2 && x > axis[i + 1]) i++;
        return i;
    }

    // Where x lies in the segment, held to 0..1 so the end rows hold beyond the axis.
    private static double fraction(double[] axis, int i, double x) {
        double t = (x - axis[i]) / (axis[i + 1] - axis[i]);
        return Math.max(0.0, Math.min(1.0, t));
    }
}
