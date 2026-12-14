package com.nachtraben.soundstage.client.audio;

import com.nachtraben.soundstage.audio.WorldNight;
import com.nachtraben.soundstage.core.acoustics.model.Ambient;
import com.nachtraben.soundstage.core.acoustics.model.ForcedSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

// The listener's sky, weather and roof exposure for the acoustic model: night as the sky darkens, rain and thunder
// where it rains rather than snows, and 0..1 exposure smoothed over about 1 s from the block column above the eyes.
final class ClientAmbient {
    // Held in steps, so a dusk or doorway crossing moves the model's inputs cleanly without per-tick allocation.
    private static final double STEPS = 64.0;
    private static final double EXPOSURE_STEP = 1.0 - Math.exp(-0.05 / 1.0);

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private Ambient held = Ambient.CLEAR_DAY;
    // The forced sky's version of held, kept so the planner sees one instance while nothing changes.
    private Ambient forced = Ambient.CLEAR_DAY;
    private Ambient forcedFrom;
    private ForcedSky forcedBy;
    private double exposureSmooth = 1.0;
    private boolean exposureReady;

    Ambient at(ClientLevel level, double x, double eyeY, double z) {
        if (level == null) return held;
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(eyeY);
        int bz = (int) Math.floor(z);
        cursor.set(bx, by, bz);
        double night = WorldNight.of(level);
        double rain = 0.0;
        double thunder = 0.0;
        if (rains(level, cursor)) {
            rain = step(level.getRainLevel(1.0f));
            thunder = step(level.getThunderLevel(1.0f));
        }
        double targetExposure = openToSky(level, bx, by, bz) ? 1.0 : 0.0;
        if (!exposureReady) {
            exposureSmooth = targetExposure;
            exposureReady = true;
        } else {
            exposureSmooth += (targetExposure - exposureSmooth) * EXPOSURE_STEP;
            if (Math.abs(targetExposure - exposureSmooth) < 0.5 / STEPS) exposureSmooth = targetExposure;
        }
        double exposure = step(exposureSmooth);
        if (night != held.night() || rain != held.rain() || thunder != held.thunder()
                || exposure != held.exposure()) {
            held = new Ambient(night, rain, thunder, exposure);
        }
        ForcedSky sky = ForcedSky.current();
        if (sky == ForcedSky.AUTO) return held;
        if (held != forcedFrom || sky != forcedBy) {
            forced = sky.apply(held);
            forcedFrom = held;
            forcedBy = sky;
        }
        return forced;
    }

    // MOTION_BLOCKING includes stone, wood, leaves and glass while ignoring air and plants.
    private static boolean openToSky(ClientLevel level, int bx, int eyeBlockY, int bz) {
        if (level.dimensionType().hasCeiling()) return false;
        return eyeBlockY >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
    }

    private static boolean rains(ClientLevel level, BlockPos pos) {
        //? if >=1.21.11 {
        /*return level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.RAIN;
        *///?} else {
        return level.getBiome(pos).value().getPrecipitationAt(pos) == Biome.Precipitation.RAIN;
        //?}
    }

    private static double step(double value) {
        double v = value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
        return Math.round(v * STEPS) / STEPS;
    }
}
