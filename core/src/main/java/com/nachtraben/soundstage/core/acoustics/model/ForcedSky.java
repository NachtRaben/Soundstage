package com.nachtraben.soundstage.core.acoustics.model;

// A listening aid an operator sets: the sky as it is (AUTO), or held at day, night, rain or a storm for everyone. The
// server and every client read the same one, so the delivery bound and the plans agree.
public enum ForcedSky {
    AUTO, DAY, NIGHT, RAIN, STORM;

    private static volatile ForcedSky current = AUTO;

    public static ForcedSky current() {
        return current;
    }

    public static void use(ForcedSky sky) {
        current = sky;
    }

    // The darkness of the sky, 0 by day and 1 at night.
    public double night(double natural) {
        return switch (this) {
            case AUTO -> natural;
            case NIGHT -> 1.0;
            case DAY, RAIN, STORM -> 0.0;
        };
    }

    // Rain and thunder where the listener's own exposure lets them in, as the game's own weather would.
    public Ambient apply(Ambient natural) {
        return switch (this) {
            case AUTO -> natural;
            case DAY -> new Ambient(0.0, 0.0, 0.0, natural.exposure());
            case NIGHT -> new Ambient(1.0, 0.0, 0.0, natural.exposure());
            case RAIN -> new Ambient(0.0, 1.0, 0.0, natural.exposure());
            case STORM -> new Ambient(0.0, 1.0, 1.0, natural.exposure());
        };
    }
}
