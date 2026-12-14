package com.nachtraben.soundstage.client.audio;

import dev.armadeus.armalib.platform.Platform;
import net.minecraft.client.resources.sounds.SoundInstance;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

// Reflective checks for Sound Physics mods: never skips front muffling merely because a mod is installed, only when
// its live configuration actually processes Soundstage's speaker sounds within range.
final class SoundPhysicsMods {
    static final boolean REMASTERED = Platform.isModLoaded("sound_physics_remastered");
    static final boolean PERFECTED = Platform.isModLoaded("sound_physics_perfected");

    private static final Object[] NO_ARGS = new Object[0];
    private static final long REFRESH_NANOS = 1_000_000_000L;
    private static long lastCheckedNanos;
    private static boolean checked;
    private static double cachedRange = -1.0;
    private static double remasteredRange = -1.0;
    private static String[] perfectedSkips = PerfectedBlacklist.NONE;

    private SoundPhysicsMods() {
    }

    // Maximum distance in blocks at which another sound mod processes occlusion for speaker sounds; negative if none.
    // Re-read at most once a second so reflection stays off the per-tick path.
    static double occlusionRange() {
        if (!REMASTERED && !PERFECTED) return -1.0;
        long now = System.nanoTime();
        if (checked && now - lastCheckedNanos < REFRESH_NANOS) return cachedRange;
        double remastered = REMASTERED ? RemasteredProbe.range() : -1.0;
        PerfectedProbe.Reading perfected = PERFECTED ? PerfectedProbe.read() : PerfectedProbe.OFF;
        remasteredRange = remastered;
        perfectedSkips = perfected.skips();
        cachedRange = Math.max(remastered, perfected.range());
        lastCheckedNanos = now;
        checked = true;
        return cachedRange;
    }

    // One speaker's range from the tick's: a speaker Perfected's blacklist names is left to Remastered, if any.
    static double occlusionRange(double range, ClientSpeaker speaker) {
        String[] skips = perfectedSkips;
        if (skips.length == 0 || !PerfectedBlacklist.names(skips, speaker.soundPhysicsName())) return range;
        return remasteredRange;
    }

    private static Field optionalField(Class<?> type, String name) {
        try {
            return type.getField(name);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static Class<?> optionalClass(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    // Sound Physics Remastered skips RECORDS sounds with setDefaultEnvironment unless updateMovingSounds is enabled.
    private static final class RemasteredProbe {
        private static boolean attempted;
        private static boolean broken;
        private static Field configField;
        private static Field enabledField;
        private static Field updateMovingField;
        private static Field maxDistanceField;
        private static Field maxOcclusionField;
        private static Method getMethod;

        static double range() {
            if (broken) return -1.0;
            try {
                Object config = config();
                if (config == null) return -1.0;
                if (!Boolean.TRUE.equals(readEntry(enabledField, config))) return -1.0;
                if (!Boolean.TRUE.equals(readEntry(updateMovingField, config))) return -1.0;
                if (maxOcclusionField != null) {
                    Object maxOcc = readEntry(maxOcclusionField, config);
                    if (maxOcc instanceof Number n && n.doubleValue() <= 0.0) return -1.0;
                }
                if (maxDistanceField != null) {
                    Object maxDist = readEntry(maxDistanceField, config);
                    if (maxDist instanceof Number n) {
                        double d = n.doubleValue();
                        return Double.isFinite(d) && d > 0.0 ? d : -1.0;
                    }
                }
                return Double.POSITIVE_INFINITY;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                broken = true;
                LoggerFactory.getLogger("Soundstage").warn(
                        "Could not read Sound Physics Remastered config ({}); keeping Soundstage's front-block muffle",
                        e.toString());
                return -1.0;
            }
        }

        private static Object config() throws ReflectiveOperationException {
            if (!attempted) {
                attempted = true;
                ClassLoader loader = SoundPhysicsMods.class.getClassLoader();
                Class<?> mod = Class.forName("com.sonicether.soundphysics.SoundPhysicsMod", false, loader);
                configField = mod.getField("CONFIG");
            }
            Object config = configField.get(null);
            if (config == null) return null;
            if (getMethod == null) {
                Class<?> configClass = config.getClass();
                enabledField = configClass.getField("enabled");
                updateMovingField = configClass.getField("updateMovingSounds");
                maxDistanceField = optionalField(configClass, "maxSoundProcessingDistance");
                maxOcclusionField = optionalField(configClass, "maxOcclusion");
                getMethod = enabledField.getType().getMethod("get");
            }
            return config;
        }

        private static Object readEntry(Field field, Object config) throws ReflectiveOperationException {
            Object entry = field.get(config);
            return entry == null ? null : getMethod.invoke(entry, NO_ARGS);
        }
    }

    // Sound Physics Perfected intercepts attenuated, non-blacklisted sounds when EFX and raycasting are active.
    private static final class PerfectedProbe {
        record Reading(double range, String[] skips) {}

        static final Reading OFF = new Reading(-1.0, PerfectedBlacklist.NONE);
        private static boolean attempted;
        private static boolean broken;
        private static Method getConfig;
        private static Field procRangeField;
        private static Field raysCastField;
        private static Field maxSoundsField;
        private static Field blacklistField;
        private static Field fxHandlerField;
        private static Field efxInitField;

        static Reading read() {
            if (broken || StreamingSoundInstance.SPEAKER_ATTENUATION == SoundInstance.Attenuation.NONE) return OFF;
            try {
                if (!attempted) resolve();
                if (fxHandlerField != null && efxInitField != null) {
                    Object handler = fxHandlerField.get(null);
                    if (handler == null || !efxInitField.getBoolean(handler)) return OFF;
                }
                Object config = getConfig.invoke(null, NO_ARGS);
                if (config == null) return OFF;
                if (raysCastField != null && raysCastField.getInt(config) <= 0) return OFF;
                if (maxSoundsField != null && maxSoundsField.getInt(config) <= 0) return OFF;
                String[] skips = blacklistField == null ? PerfectedBlacklist.NONE
                        : PerfectedBlacklist.entries(blacklistField.get(config));
                if (procRangeField == null) return new Reading(Double.POSITIVE_INFINITY, skips);
                int procRange = procRangeField.getInt(config);
                if (procRange == -1) return new Reading(Double.POSITIVE_INFINITY, skips);
                return procRange > 0 ? new Reading(procRange, skips) : OFF;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                broken = true;
                LoggerFactory.getLogger("Soundstage").warn(
                        "Could not read Sound Physics Perfected config ({}); keeping Soundstage's front-block muffle",
                        e.toString());
                return OFF;
            }
        }

        private static void resolve() throws ReflectiveOperationException {
            attempted = true;
            ClassLoader loader = SoundPhysicsMods.class.getClassLoader();
            Class<?> configClass = Class.forName("com.redsmods.sound_physics_perfected.config.Config", false, loader);
            getConfig = configClass.getMethod("getInstance");
            procRangeField = optionalField(configClass, "procRange");
            raysCastField = optionalField(configClass, "raysCast");
            maxSoundsField = optionalField(configClass, "maxSounds");
            blacklistField = optionalField(configClass, "soundBlacklist");
            Class<?> rayHelper = optionalClass("com.redsmods.sound_physics_perfected.RaycastingHelper", loader);
            if (rayHelper != null) {
                fxHandlerField = optionalField(rayHelper, "fxHandler");
                if (fxHandlerField != null) {
                    efxInitField = optionalField(fxHandlerField.getType(), "efxInitialized");
                }
            }
        }
    }
}
