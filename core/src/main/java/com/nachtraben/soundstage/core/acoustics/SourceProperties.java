package com.nachtraben.soundstage.core.acoustics;

public record SourceProperties(Falloff falloff, float range, float referenceDistance, float exponent, float radius,
                               float dirX, float dirY, float dirZ,
                               float coneInner, float coneOuter, float coneOuterGain, float coneOuterGainHf) {
    public enum Falloff { LINEAR, EXPONENT }

    // OpenAL refuses a value outside its range and keeps the old one, so every field is cut to what it accepts here.
    public SourceProperties {
        falloff = falloffOf(falloff);
        range = atLeastZero(range, 0.0f);
        referenceDistance = referenceOf(referenceDistance, range);
        exponent = (float) exponentOf(exponent);
        radius = atLeastZero(radius, 0.0f);
        boolean aimed = finite(dirX, dirY, dirZ);
        dirX = direction(dirX, aimed);
        dirY = direction(dirY, aimed);
        dirZ = direction(dirZ, aimed);
        coneInner = between(coneInner, 360.0f, 360.0f);
        coneOuter = between(coneOuter, 360.0f, 360.0f);
        coneOuterGain = between(coneOuterGain, 1.0f, 1.0f);
        coneOuterGainHf = between(coneOuterGainHf, 1.0f, 1.0f);
    }

    // What the game sets for any placed sound: straight to nothing at its range, a point, alike from every side.
    public static SourceProperties vanilla(float range) {
        return new SourceProperties(Falloff.LINEAR, range, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f,
                360.0f, 360.0f, 1.0f, 1.0f);
    }

    public boolean sameFalloff(SourceProperties other) {
        return other != null && falloff == other.falloff && range == other.range
                && referenceDistance == other.referenceDistance && exponent == other.exponent;
    }

    public boolean sameRadius(SourceProperties other) {
        return other != null && radius == other.radius;
    }

    public boolean sameCone(SourceProperties other) {
        return other != null && dirX == other.dirX && dirY == other.dirY && dirZ == other.dirZ
                && coneInner == other.coneInner && coneOuter == other.coneOuter
                && coneOuterGain == other.coneOuterGain;
    }

    public boolean sameConeHf(SourceProperties other) {
        return other != null && coneOuterGainHf == other.coneOuterGainHf;
    }

    // Whether the record made from these raw values would equal this one, without making it.
    public boolean matches(Falloff falloff, float range, float referenceDistance, float exponent, float radius,
                           float dirX, float dirY, float dirZ, float coneInner, float coneOuter,
                           float coneOuterGain, float coneOuterGainHf) {
        float cutRange = atLeastZero(range, 0.0f);
        boolean aimed = finite(dirX, dirY, dirZ);
        return this.falloff == falloffOf(falloff) && this.range == cutRange
                && this.referenceDistance == referenceOf(referenceDistance, cutRange)
                && this.exponent == (float) exponentOf(exponent)
                && this.radius == atLeastZero(radius, 0.0f)
                && this.dirX == direction(dirX, aimed) && this.dirY == direction(dirY, aimed)
                && this.dirZ == direction(dirZ, aimed)
                && this.coneInner == between(coneInner, 360.0f, 360.0f)
                && this.coneOuter == between(coneOuter, 360.0f, 360.0f)
                && this.coneOuterGain == between(coneOuterGain, 1.0f, 1.0f)
                && this.coneOuterGainHf == between(coneOuterGainHf, 1.0f, 1.0f);
    }

    private static Falloff falloffOf(Falloff falloff) {
        return falloff == null ? Falloff.LINEAR : falloff;
    }

    // A reference distance beyond the range would put the falloff past the point where the sound ends.
    private static float referenceOf(float referenceDistance, float cutRange) {
        return Math.min(atLeastZero(referenceDistance, 0.0f), cutRange);
    }

    // Not a number is 1, and the rest is cut to what a float holds: an infinite power turns a ratio of 1 into NaN.
    static double exponentOf(double exponent) {
        if (Double.isNaN(exponent)) return 1.0;
        return Math.max(0.0, Math.min(exponent, Float.MAX_VALUE));
    }

    private static boolean finite(float x, float y, float z) {
        return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z);
    }

    // A direction that is not finite on any axis is no direction; adding zero turns -0.0 into 0.0.
    private static float direction(float value, boolean aimed) {
        return aimed ? value + 0.0f : 0.0f;
    }

    // NaN has no order, so it takes the fallback; an infinite value is the largest finite one.
    private static float atLeastZero(float value, float fallback) {
        if (Float.isNaN(value)) return fallback;
        return Math.max(0.0f, Math.min(value, Float.MAX_VALUE));
    }

    private static float between(float value, float max, float fallback) {
        if (Float.isNaN(value)) return fallback;
        return Math.max(0.0f, Math.min(value, max));
    }
}
