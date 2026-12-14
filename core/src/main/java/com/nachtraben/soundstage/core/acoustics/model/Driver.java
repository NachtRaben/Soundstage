package com.nachtraben.soundstage.core.acoustics.model;

// A kind's real drivers: count, effective area, linear travel, box, how many times less a horn's loading moves them
// (1 for any other box), and the frame's outside diameter, which only the drawing reads.
public record Driver(int count, double coneAreaCm2, double xmaxMm, Box box, double loading, double frameMm) {
    // A frame's outside diameter against the cone's effective one, for a driver with no published frame.
    public static final double FRAME_PER_EFFECTIVE_DIAMETER = 1.45;

    // How a cabinet loads its cones: a port or a passive radiator takes over near its tuning; a horn loads them
    // throughout from a sealed chamber behind them.
    public enum Box {
        SEALED,
        VENTED,
        PASSIVE_RADIATOR,
        HORN;

        public boolean tuned() {
            return this == VENTED || this == PASSIVE_RADIATOR;
        }
    }

    public Driver {
        if (count < 1 || !(coneAreaCm2 > 0.0) || !(xmaxMm > 0.0) || box == null || !(loading >= 1.0)
                || !(frameMm > 0.0)) {
            throw new IllegalArgumentException("a driver needs a count, an area, a travel, a box, a loading"
                    + " of 1 or more and a frame");
        }
    }

    public Driver(int count, double coneAreaCm2, double xmaxMm, Box box, double loading) {
        this(count, coneAreaCm2, xmaxMm, box, loading, derivedFrameMm(coneAreaCm2));
    }

    public static double derivedFrameMm(double coneAreaCm2) {
        return 20.0 * Math.sqrt(coneAreaCm2 / Math.PI) * FRAME_PER_EFFECTIVE_DIAMETER;
    }

    // The real cone's linear travel as a share of its frame's diameter: the stroke a drawing of that frame shows.
    public double strokeOfFrame() {
        return xmaxMm / frameMm;
    }
}
