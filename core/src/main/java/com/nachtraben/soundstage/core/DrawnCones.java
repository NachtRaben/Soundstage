package com.nachtraben.soundstage.core;

// How far a drawn cone moves at Xmax: as far against its size as the real one against its frame, and drawn cones
// that differ in number from the modelled ones share the modelled area, so they move the air the model moves.
public final class DrawnCones {
    // Under about half a pixel a cone's whole stroke can't be seen, so it rests.
    public static final double READABLE_PX = 0.5;

    private DrawnCones() {
    }

    // tan(fov/2) from a perspective projection's second row; the row's length survives the view tilt a hurt or a
    // portal folds into it, so a spyglass's or a sprint's field of view is read as drawn.
    public static double tanHalfFov(double m01, double m11, double m21) {
        double scale = Math.sqrt(m01 * m01 + m11 * m11 + m21 * m21);
        return scale > 0.0 ? 1.0 / scale : Double.NaN;
    }

    // Each drawn cone's displacement at Xmax, in its diameters' unit: its own real cone's when the counts agree,
    // else the modelled volume (each at the drawn cones' mean area) over the drawn area.
    public static void displacements(double strokeOfFrame, int modelled, float[] diameters, int count,
                                     float[] out) {
        if (count <= 0) return;
        if (count == modelled) {
            for (int i = 0; i < count; i++) out[i] = (float) (strokeOfFrame * diameters[i]);
            return;
        }
        double squares = 0.0;
        for (int i = 0; i < count; i++) squares += (double) diameters[i] * diameters[i];
        double meanDiameter = Math.sqrt(squares / count);
        float each = (float) ((double) modelled / count * strokeOfFrame * meanDiameter);
        for (int i = 0; i < count; i++) out[i] = each;
    }

    // A displacement as a stroke of a part's own drawn travel limit (WooferKinematics.MAX_TRAVEL of its unit), held
    // at the soft limit's knee so there is room to ease past Xmax.
    public static float stroke(double displacement, double unitLength) {
        if (!(displacement > 0.0) || !(unitLength > 0.0)) return 0f;
        return (float) Math.min(displacement / (WooferKinematics.MAX_TRAVEL * unitLength),
                WooferKinematics.SOFT_LIMIT_KNEE);
    }

    // Whether a stroke of strokeBlocks seen distance blocks away spans at least READABLE_PX on a screen heightPx tall
    // whose vertical half view has the tangent tanHalfFov.
    public static boolean readable(double strokeBlocks, double distance, double tanHalfFov, double heightPx) {
        if (!(distance > 0.0) || !(tanHalfFov > 0.0)) return true;
        return strokeBlocks * heightPx * 0.5 >= READABLE_PX * distance * tanHalfFov;
    }

    // How many audio frames the rear of a cardioid box plays behind its front: the path round the box at the speed of
    // sound.
    public static double rearDelayFrames(double depthMetres, double soundSpeed) {
        return depthMetres / soundSpeed / (AudibleClock.NANOS_PER_FRAME / 1e9);
    }
}
