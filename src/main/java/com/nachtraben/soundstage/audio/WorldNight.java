package com.nachtraben.soundstage.audio;

import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import net.minecraft.world.level.Level;

// How dark a level's sky is, from its own clock: the server's delivery and the client's planner read the same value.
public final class WorldNight {
    private WorldNight() {
    }

    // An operator's forced sky holds everywhere, fixed-time dimensions included.
    public static double of(Level level) {
        double natural = level == null || level.dimensionType().hasFixedTime() ? 0.0 : Ambient.nightAt(dayTime(level));
        return ForcedSky.current().night(natural);
    }

    // Worked out from the day's time as the game did before 1.21.11, which no longer offers the sun's angle.
    private static long dayTime(Level level) {
        //? if >=26.1 {
        /*return level.getDefaultClockTime();
        *///?} else {
        return level.getDayTime();
        //?}
    }
}
