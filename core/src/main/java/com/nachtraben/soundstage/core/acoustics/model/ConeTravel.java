package com.nachtraben.soundstage.core.acoustics.model;

import com.nachtraben.soundstage.core.dsp.Biquad;
import com.nachtraben.soundstage.core.dsp.FilterChain;

// A cone's travel as a share of its linear limit, from the pressure its speaker makes: a piston of area Sd makes
// p = rho Sd a / (2 pi k r) at r, k 2 in free space and 1 on a plane; the drawn cone and the level both read it.
public final class ConeTravel {
    private static final double REFERENCE_PASCALS = 20e-6;

    private ConeTravel() {
    }

    // Travel per unit of the speaker's voiced samples, the kind playing its rating at full scale. The law needs the
    // pressure the box makes, so samples a receiver's high-pass reached without the kind's own roll-off take it here.
    public static FilterChain filter(KindSpec kind, Driver driver, double rate, boolean samplesCarryRollOff) {
        double tuning = 2.0 * Math.PI * kind.hpHz;
        // A port or radiator scales the cone's travel by (s^2 + s w/Q + w^2) / s^2: near still at w, free below it.
        double port = driver.box().tuned() ? 1.0 : 0.0;
        return law(kind, driver, rate, samplesCarryRollOff, 1.0, port * tuning / kind.cones.boxLossQ(),
                port * tuning * tuning);
    }

    // A passive radiator's travel per unit of cone area over its own, in the cone's Xmax: the box keeps its volume, so
    // it moves -(s w/Q + w^2) / (s^2 + s w/Q + w^2) of the cone's, most at tuning and against the cone below it.
    public static FilterChain radiatorFilter(KindSpec kind, Driver driver, double rate, boolean samplesCarryRollOff) {
        double tuning = 2.0 * Math.PI * kind.hpHz;
        return law(kind, driver, rate, samplesCarryRollOff, 0.0, -tuning / kind.cones.boxLossQ(), -tuning * tuning);
    }

    private static FilterChain law(KindSpec kind, Driver driver, double rate, boolean samplesCarryRollOff,
                                   double boxS2, double boxS1, double boxS0) {
        double tuning = 2.0 * Math.PI * kind.hpHz;
        double hold = tuning * kind.cones.protectionRatio();
        double holdDamping = hold / Biquad.BUTTERWORTH_Q;
        double warp = hold / Math.tan(hold / (2.0 * rate));
        Biquad box = bilinear(warp, boxS2, boxS1, boxS0, 1.0, holdDamping, hold * hold);
        Biquad travel = bilinear(warp, 0.0, 0.0,
                travelPerPressure(kind, driver) * fullScalePascals(kind) / driver.loading(),
                1.0, holdDamping, hold * hold);
        FilterChain cone = new FilterChain(box, travel);
        return samplesCarryRollOff ? cone : KindResponse.highPass(kind, rate).then(cone);
    }

    // Metres of travel per unit of the pressure's second integral, as a share of Xmax.
    private static double travelPerPressure(KindSpec kind, Driver driver) {
        double space = kind.ratedInHalfSpace ? 2.0 * Math.PI : 4.0 * Math.PI;
        double area = driver.count() * driver.coneAreaCm2() * 1e-4;
        return space / (kind.cones.airDensity() * area * driver.xmaxMm() * 1e-3);
    }

    private static double fullScalePascals(KindSpec kind) {
        return REFERENCE_PASCALS * Math.pow(10.0, kind.ratingDb / 20.0);
    }

    // The analogue section (b2 s^2 + b1 s + b0) / (a2 s^2 + a1 s + a0), warped to match at its poles.
    private static Biquad bilinear(double k, double b2, double b1, double b0, double a2, double a1, double a0) {
        double kk = k * k;
        return new Biquad(b2 * kk + b1 * k + b0, 2.0 * (b0 - b2 * kk), b2 * kk - b1 * k + b0,
                a2 * kk + a1 * k + a0, 2.0 * (a0 - a2 * kk), a2 * kk - a1 * k + a0);
    }
}
