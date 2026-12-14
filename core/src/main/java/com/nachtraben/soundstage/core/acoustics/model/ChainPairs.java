package com.nachtraben.soundstage.core.acoustics.model;

// A receiver's distinct chains and the coherence table of every pair of them, refreshed only when its members' kinds or
// crossover change; a member names its chain by its index here.
public final class ChainPairs {
    // Delays a pair's shape moments are kept at besides in step; they change only when a speaker's delay is set.
    private static final int DELAYS = 4;

    private Chain[] chains = new Chain[4];
    private double[][] tables = new double[16][];
    private double[] signs = new double[16];
    // Per ordered pair: its shape moments in step, and at the delays last asked for.
    private double[][] inStep = new double[16][];
    private double[][][] delayed = new double[16][][];
    private double[][] delays = new double[16][];
    private int[] nextDelay = new int[16];
    private GroupCoherence law;
    private int count;

    public int count() {
        return count;
    }

    public void clear() {
        count = 0;
    }

    // The chain's index here, added if new.
    public int add(Chain chain) {
        for (int i = 0; i < count; i++) {
            if (chains[i] == chain) return i;
        }
        if (count == chains.length) {
            Chain[] grown = new Chain[2 * count];
            System.arraycopy(chains, 0, grown, 0, count);
            chains = grown;
        }
        chains[count] = chain;
        return count++;
    }

    // Takes every pair's table from the planner's, once the chains are added.
    public void pair(ChainTables all) {
        law = all.law();
        if (tables.length < count * count) {
            tables = new double[count * count][];
            signs = new double[count * count];
            inStep = new double[count * count][];
            delayed = new double[count * count][][];
            delays = new double[count * count][];
            nextDelay = new int[count * count];
        }
        for (int i = 0; i < count; i++) {
            for (int j = 0; j < count; j++) {
                int k = i * count + j;
                tables[k] = all.table(chains[i], chains[j]);
                signs[k] = chains[i].id() <= chains[j].id() ? 1.0 : -1.0;
                inStep[k] = new double[Bands.COUNT * GroupCoherence.MOMENTS];
                law.moments(chains[i], chains[j], 0.0, inStep[k]);
                delayed[k] = new double[DELAYS][];
                delays[k] = new double[DELAYS];
                nextDelay[k] = 0;
            }
        }
    }

    // Chains i and j's shape moments at a delay dr between them, i's less j's in metres (GroupCoherence.moments):
    // in step from the table made with the pair, at a delay from the last few asked for, else worked out now.
    public double[] moments(int i, int j, double dr) {
        int k = i * count + j;
        if (law.position(dr) < 0.0) return inStep[k];
        for (int d = 0; d < DELAYS; d++) {
            if (delayed[k][d] != null && delays[k][d] == dr) return delayed[k][d];
        }
        int d = nextDelay[k];
        nextDelay[k] = (d + 1) % DELAYS;
        if (delayed[k][d] == null) delayed[k][d] = new double[Bands.COUNT * GroupCoherence.MOMENTS];
        delays[k][d] = dr;
        law.moments(chains[i], chains[j], dr, delayed[k][d]);
        return delayed[k][d];
    }

    // Chains i and j's mean cross-spectrum in a region at a table position, dr being i's arrival less j's.
    public double at(int i, int j, int band, double position, double dr) {
        int k = i * count + j;
        return GroupCoherence.at(tables[k], band, position, dr < 0.0 ? -signs[k] : signs[k]);
    }
}
