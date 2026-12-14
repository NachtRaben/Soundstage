package com.nachtraben.soundstage.core.acoustics.model;

// Two-axis elliptical software directivity.
public final class Directivity {
    private Directivity() {
    }

    // Smoothstep off-axis factor in [0, 1] from speaker aim (dir) and vector from speaker to listener (to).
    public static double shape(KindSpec k, double dirX, double dirY, double dirZ,
                               double toX, double toY, double toZ) {
        if (k == null || k.omni()) return 0.0;
        double aim = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        double dist = Math.sqrt(toX * toX + toY * toY + toZ * toZ);
        if (!(aim > 1e-6) || !(dist > 1e-6)) return 0.0;
        double fx = dirX / aim;
        double fy = dirY / aim;
        double fz = dirZ / aim;
        double vx = toX / dist;
        double vy = toY / dist;
        double vz = toZ / dist;
        // Horizontal right perpendicular to forward; fixed fallback when aimed straight up or down.
        double h = Math.hypot(fx, fz);
        double rx = h > 1e-6 ? -fz / h : 1.0;
        double rz = h > 1e-6 ? fx / h : 0.0;
        // Local up = r x f (ry is 0).
        double ux = -rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy;
        double vf = vx * fx + vy * fy + vz * fz;
        double vr = vx * rx + vz * rz;
        double vu = vx * ux + vy * uy + vz * uz;
        double rho = Math.hypot(vr, vu);
        double thetaDeg = Math.toDegrees(Math.atan2(rho, vf));
        double cosPsi = rho > 1e-9 ? Math.abs(vr) / rho : 1.0;
        double sinPsi = rho > 1e-9 ? Math.abs(vu) / rho : 0.0;
        return shapeAt(k.beam, thetaDeg, cosPsi, sinPsi);
    }

    // Smoothstep off-axis factor in [0, 1] at polar angle thetaDeg and transverse azimuth (cosPsi, sinPsi).
    static double shapeAt(double[] beam, double thetaDeg, double cosPsi, double sinPsi) {
        double hi = beam[0] * 0.5;
        double ho = beam[1] * 0.5;
        double vi = beam[2] * 0.5;
        double vo = beam[3] * 0.5;
        double inner = 1.0 / Math.hypot(cosPsi / hi, sinPsi / vi);
        double outer = 1.0 / Math.hypot(cosPsi / ho, sinPsi / vo);
        double u = (thetaDeg - inner) / Math.max(1e-6, outer - inner);
        return Smooth.step(u);
    }

    // Off-axis attenuation in dB (<= 0) for one band along the horizontal plane at deg off axis.
    public static double polarDb(KindSpec k, double deg, int band) {
        if (k == null || k.omni()) return 0.0;
        double cut = k.rearDb[band];
        if (cut >= 0.0) return 0.0;
        return shapeAt(k.beam, Math.abs(deg), 1.0, 0.0) * cut;
    }

    // Off-axis attenuation in dB (<= 0) for one band along the vertical plane at deg off axis.
    public static double verticalPolarDb(KindSpec k, double deg, int band) {
        if (k == null || k.omni()) return 0.0;
        double cut = k.rearDb[band];
        if (cut >= 0.0) return 0.0;
        return shapeAt(k.beam, Math.abs(deg), 0.0, 1.0) * cut;
    }

    // Off-axis attenuation in dB (<= 0) for one band from 3D aim and speaker-to-listener vector.
    public static double polarDb(KindSpec k, double dirX, double dirY, double dirZ,
                                 double toX, double toY, double toZ, int band) {
        if (k == null || k.omni()) return 0.0;
        double cut = k.rearDb[band];
        if (cut >= 0.0) return 0.0;
        return shape(k, dirX, dirY, dirZ, toX, toY, toZ) * cut;
    }
}
