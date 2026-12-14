package com.nachtraben.soundstage.core.acoustics.model;

// The one stage that is not physics: each region driven by its own level, 1:1 to its knee and 1/ratio above it through
// a soft knee, under a top that keeps the true peak at the ceiling.
public final class RenderingMap {
    private static final double SETTLED_DB = 0.01;
    private final double[] kneeDb;
    private final double[] ratio;
    private final double widthDb;
    private final double attack;
    private final double release;
    private final double topDb;
    private final double filterCrestDb;

    // kneeDb[b] ends region b's 1:1 part; the soft knee runs widthDb above it. Times are in seconds, the tick's too.
    public RenderingMap(double[] kneeDb, double[] ratio, double widthDb, double attackSeconds, double releaseSeconds,
                        double tickSeconds, double ceilingDbtp, double truePeakDbfs, double filterCrestDb) {
        this.kneeDb = kneeDb.clone();
        this.ratio = ratio.clone();
        this.widthDb = widthDb;
        this.attack = 1.0 - Math.exp(-tickSeconds / attackSeconds);
        this.release = 1.0 - Math.exp(-tickSeconds / releaseSeconds);
        this.topDb = ceilingDbtp - truePeakDbfs - filterCrestDb;
        this.filterCrestDb = filterCrestDb;
    }

    public double kneeDb(int band) {
        return kneeDb[band];
    }

    public double ratio(int band) {
        return ratio[band];
    }

    public double widthDb() {
        return widthDb;
    }

    // The highest transfer any region may render at, in dB under full scale.
    public double topDb() {
        return topDb;
    }

    // How far the voices' filters lift a recording's true peak over its loudest region's transfer.
    public double filterCrestDb() {
        return filterCrestDb;
    }

    // What the map takes off a region at this input level: 0 up to the knee.
    public double shiftDb(int band, double inputDb) {
        double over = inputDb - kneeDb[band];
        if (!(over > 0.0)) return 0.0;
        double slope = 1.0 / ratio[band] - 1.0;
        if (over < widthDb) return slope * over * over / (2.0 * widthDb);
        return slope * (over - widthDb / 2.0);
    }

    // One tick of the input's smoothing: quick to rise, about a second to fall; NaN held means no history yet.
    public double smooth(double held, double inputDb) {
        if (Double.isNaN(held) || inputDb == Double.NEGATIVE_INFINITY || held == Double.NEGATIVE_INFINITY) {
            return inputDb;
        }
        double next = held + (inputDb - held) * (inputDb > held ? attack : release);
        // Settles on the input once inaudibly close, so a still listener's sums stop changing seconds after a move.
        return Math.abs(inputDb - next) < SETTLED_DB ? inputDb : next;
    }
}
