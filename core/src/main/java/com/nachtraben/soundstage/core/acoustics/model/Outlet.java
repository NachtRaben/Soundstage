package com.nachtraben.soundstage.core.acoustics.model;

// One reflex port or passive radiator opening on a cabinet, in centimetres from its drawn geometry.
public record Outlet(Face face, double areaCm2, double perimeterCm, double gapCm) {
    // Local cabinet face before yaw, mount and mirroring (FRONT is -Z, LEFT is -X).
    public enum Face {
        FRONT, BACK, LEFT, RIGHT, DOWN, UP;

        public Face mirrored() {
            if (this == LEFT) return RIGHT;
            if (this == RIGHT) return LEFT;
            return this;
        }
    }

    // One pixel in centimetres (16 px = 1 block = 100 cm).
    public static final double CM_PER_PX = 6.25;
    // Rear port bore fraction of outer radius and lip projection past the back wall, in pixels.
    public static final double REAR_PORT_BORE_RATIO = 0.72;
    public static final double REAR_PORT_LIP_PX = 0.14;
    // Front slot flange inset on each side, in pixels.
    public static final double SLOT_RIM_PX = 0.20;

    public Outlet {
        if (face == null) throw new IllegalArgumentException("face");
        if (areaCm2 <= 0.0 || !Double.isFinite(areaCm2)) throw new IllegalArgumentException("areaCm2");
        if (perimeterCm <= 0.0 || !Double.isFinite(perimeterCm)) throw new IllegalArgumentException("perimeterCm");
        if (gapCm < 0.0 || !Double.isFinite(gapCm)) throw new IllegalArgumentException("gapCm");
    }

    // Retained port-pressure screen a = min(1, P * g / A); below 1 chokes when a block sits flush on this face.
    public double screen() {
        return Math.min(1.0, perimeterCm * gapCm / areaCm2);
    }

    public boolean chokes() {
        return screen() < 1.0;
    }

    public static Outlet circle(Face face, double radiusCm, double gapCm) {
        return new Outlet(face, Math.PI * radiusCm * radiusCm, 2.0 * Math.PI * radiusCm, gapCm);
    }

    public static Outlet rect(Face face, double widthCm, double heightCm, double gapCm) {
        return new Outlet(face, widthCm * heightCm, 2.0 * (widthCm + heightCm), gapCm);
    }

    // Rear circular port from its drawn outer radius and cabinet back wall z1 in pixels.
    public static Outlet rearPortPx(double outerRadiusPx, double backZ1Px) {
        double radiusCm = outerRadiusPx * REAR_PORT_BORE_RATIO * CM_PER_PX;
        double gapCm = Math.max(0.0, 16.0 - backZ1Px - REAR_PORT_LIP_PX) * CM_PER_PX;
        return circle(Face.BACK, radiusCm, gapCm);
    }

    // Front rectangular slot or shelf port from its drawn size, height and baffle z (z0 + recess) in pixels.
    public static Outlet frontSlotPx(double widthPx, double heightPx, double baffleZPx) {
        double widthCm = (widthPx - 2.0 * SLOT_RIM_PX) * CM_PER_PX;
        double heightCm = (heightPx - 2.0 * SLOT_RIM_PX) * CM_PER_PX;
        return rect(Face.FRONT, widthCm, heightCm, Math.max(0.0, baffleZPx) * CM_PER_PX);
    }

    // Circular side passive radiator from its drawn radius and shell clearance in pixels.
    public static Outlet sideRadiatorCirclePx(Face face, double radiusPx, double gapPx) {
        return circle(face, radiusPx * CM_PER_PX, Math.max(0.0, gapPx) * CM_PER_PX);
    }

    // Rectangular side passive radiator from its drawn aperture and clearance in pixels.
    public static Outlet sideRadiatorRectPx(Face face, double widthPx, double heightPx, double gapPx) {
        return rect(face, widthPx * CM_PER_PX, heightPx * CM_PER_PX, Math.max(0.0, gapPx) * CM_PER_PX);
    }
}
