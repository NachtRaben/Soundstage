package com.nachtraben.soundstage.core.acoustics;

// Where a speaker points, as the server sends it: a yaw and a pitch, each one byte of a turn in 256 steps. Yaw 0
// faces north (-z) and grows towards west; pitch above 0 points up.
public final class Aim {
    // 1.4 degrees a step, finer than any speaker's beam can be told apart.
    public static final float DEGREES_PER_STEP = 360.0f / 256.0f;
    public static final float MIN_PITCH = -105.0f;
    public static final float MAX_PITCH = 85.0f;
    public static final int MIN_PITCH_STEP = Math.round(MIN_PITCH / DEGREES_PER_STEP);
    public static final int MAX_PITCH_STEP = Math.round(MAX_PITCH / DEGREES_PER_STEP);

    private Aim() {
    }

    public static int yawStep(float degrees) {
        if (!Float.isFinite(degrees)) return 0;
        float turned = degrees % 360.0f;
        if (turned < 0.0f) turned += 360.0f;
        return Math.round(turned / DEGREES_PER_STEP) & 0xFF;
    }

    public static int pitchStep(float degrees) {
        if (!Float.isFinite(degrees)) return 0;
        float held = Math.max(MIN_PITCH, Math.min(MAX_PITCH, degrees));
        return Math.max(MIN_PITCH_STEP, Math.min(MAX_PITCH_STEP, Math.round(held / DEGREES_PER_STEP)));
    }

    // The yaw a flat face has when it looks along (x, z), one of a block's four sides.
    public static float yawOf(int stepX, int stepZ) {
        return (float) Math.toDegrees(Math.atan2(-stepX, -stepZ));
    }

    public static float dirX(int yawStep, int pitchStep) {
        return (float) (-Math.sin(yawRadians(yawStep)) * Math.cos(pitchRadians(pitchStep)));
    }

    public static float dirY(int pitchStep) {
        return (float) Math.sin(pitchRadians(pitchStep));
    }

    public static float dirZ(int yawStep, int pitchStep) {
        return (float) (-Math.cos(yawRadians(yawStep)) * Math.cos(pitchRadians(pitchStep)));
    }

    private static double yawRadians(int step) {
        return Math.toRadians((step & 0xFF) * DEGREES_PER_STEP);
    }

    private static double pitchRadians(int step) {
        return Math.toRadians(step * DEGREES_PER_STEP);
    }
}
