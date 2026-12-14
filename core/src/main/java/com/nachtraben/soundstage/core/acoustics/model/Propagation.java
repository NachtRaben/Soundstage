package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.acoustics.AirAbsorption;

// Spreading softened within a cabinet's size, ISO 9613-1 air, the ISO 9613-2 ground term and an average world's loss,
// over distances in blocks: a block of path is metresPerBlock metres of each (of spreading under METRES only).
public final class Propagation {
    // BLOCKS: spreading counts blocks, the world a scale model of full-size speakers. METRES: it counts the metres.
    public enum Spreading { BLOCKS, METRES }

    private final double airMaxMetres;
    private final double metresPerBlock;
    private final double spreadPerBlock;
    private final double[] flatAirDb;
    private final AirAbsorption air;
    private final Ground ground;
    private final WorldLoss world;

    public Propagation(double airMaxMetres, Programme programme, AirAbsorption air, Ground ground, WorldLoss world) {
        this(airMaxMetres, programme, air, ground, world, Spreading.BLOCKS);
    }

    public Propagation(double airMaxMetres, Programme programme, AirAbsorption air, Ground ground, WorldLoss world,
                       Spreading spreading) {
        this.airMaxMetres = airMaxMetres;
        this.metresPerBlock = ground.metresPerBlock();
        this.spreadPerBlock = spreading == Spreading.METRES ? metresPerBlock : 1.0;
        this.air = air;
        this.ground = ground;
        this.world = world;
        double[] pink = new double[Bands.COUNT * Regions.GRID];
        for (int b = 0; b < Bands.COUNT; b++) {
            for (int i = 0; i < Regions.GRID; i++) pink[b * Regions.GRID + i] = programme.weight(b, i);
        }
        this.flatAirDb = AirLoss.table(pink, programme.regions(), air);
    }

    public double airMaxMetres() {
        return airMaxMetres;
    }

    public Ground ground() {
        return ground;
    }

    public AirAbsorption air() {
        return air;
    }

    // A flat chain's air over distance (AirLoss): the programme's spectrum alone, as reach takes a source of no kind.
    public double[] flatAirDb() {
        return flatAirDb;
    }

    public double metresPerBlock() {
        return metresPerBlock;
    }

    // Spreading in dB over max(1, hypot(r, halfSize)) at r blocks: a rating at 1 m is a far-field figure.
    public double spreadDb(double r, double halfSize) {
        return 20.0 * Math.log10(Math.max(1.0, Math.hypot(r * spreadPerBlock, halfSize)));
    }

    // The metres of air past the rating's 1 m at r blocks, clamped to the fitted range; the planner and AirFilter both
    // use it.
    public double airMetres(double r) {
        return Math.max(0.0, Math.min(r * metresPerBlock, airMaxMetres) - 1.0);
    }

    // The average world's loss over a path of r blocks, night 0 by day and 1 at night: the planner, reach and the
    // delivery bound all take it here, over the true distance, so flying is heard as walking is.
    public double worldDb(int band, double r, double night) {
        return world.db(band, r * metresPerBlock, night);
    }

    // Everything but spreading and air: the ground over dp blocks of ground and the world over the same, a flat chain.
    public double groundDb(int band, double dp, double hs, double night) {
        return ground.regionDb(band, dp, hs) + worldDb(band, dp, night);
    }

    // The whole loss for a source of no size over flat ground with heights unknown, as reach and the bound take it:
    // the region's ground rows weighed by shares, its air from an AirLoss table, and the world.
    public double lossDb(int band, double r, double night, double[] shares, double[] airDb) {
        return lossDb(band, r, night, shares, airDb, Double.NaN);
    }

    // The same with the source hs over the ground, or the ground's fixed height for NaN.
    public double lossDb(int band, double r, double night, double[] shares, double[] airDb, double sourceHeight) {
        double hs = Double.isNaN(sourceHeight) ? ground.reachSourceHeight() : sourceHeight;
        return spreadDb(r, 0.0) + AirLoss.db(airDb, band, AirLoss.position(airMetres(r)))
                + ground.regionDb(band, r, hs, shares) + worldDb(band, r, night);
    }

    // A flat chain's.
    public double lossDb(int band, double r, double night) {
        return lossDb(band, r, night, ground.pinkShares(), flatAirDb);
    }

    // Level at r of a source that is l1 at 1 m.
    public double levelDb(double l1, int band, double r, double night) {
        return l1 - lossDb(band, r, night);
    }
}
