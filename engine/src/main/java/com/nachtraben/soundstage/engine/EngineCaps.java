package com.nachtraben.soundstage.engine;

import com.nachtraben.soundstage.core.PauseFade;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.SOFTHRTF;

public record EngineCaps(boolean sourceDistanceModel, boolean sourceRadius, boolean efx, boolean deferredUpdates,
                         boolean float32, boolean hrtf, Clock clock) {

    // What the device tells of its own clock; refreshHz is 0 when it doesn't say how often it mixes. pauseFadeNanos is
    // the stretch a paused sound fades over and plays again on resume (PauseFade), 0 where it is not known.
    public record Clock(boolean deviceClock, boolean sourceLatency, boolean startDelay, int refreshHz,
                        long pauseFadeNanos) {
        public static final Clock NONE = new Clock(false, false, false, 0, 0L);
    }

    // Once per sound-engine start, with its context current: the answers hold for the life of the context.
    public static EngineCaps read() {
        long context = ALC10.alcGetCurrentContext();
        long device = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        // Drain pending errors before and after extension probes.
        AL10.alGetError();
        if (device != 0L) ALC10.alcGetError(device);
        EngineCaps caps = new EngineCaps(
                AL10.alIsExtensionPresent("AL_EXT_source_distance_model"),
                AL10.alIsExtensionPresent("AL_EXT_SOURCE_RADIUS"),
                device != 0L && ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX"),
                AL10.alIsExtensionPresent("AL_SOFT_deferred_updates"),
                AL10.alIsExtensionPresent("AL_EXT_FLOAT32"),
                device != 0L && ALC10.alcIsExtensionPresent(device, "ALC_SOFT_HRTF")
                        && ALC10.alcGetInteger(device, SOFTHRTF.ALC_HRTF_SOFT) != 0,
                clock(device));
        AL10.alGetError();
        if (device != 0L) ALC10.alcGetError(device);
        return caps;
    }

    private static Clock clock(long device) {
        if (device == 0L) return Clock.NONE;
        boolean deviceClock = ALC10.alcIsExtensionPresent(device, "ALC_SOFT_device_clock");
        boolean sourceLatency = AL10.alIsExtensionPresent("AL_SOFT_source_latency");
        boolean startDelay = AL10.alIsExtensionPresent("AL_SOFT_source_start_delay");
        ALC10.alcGetError(device);
        int refresh = ALC10.alcGetInteger(device, ALC10.ALC_REFRESH);
        boolean answered = ALC10.alcGetError(device) == ALC10.ALC_NO_ERROR;
        int frequency = ALC10.alcGetInteger(device, ALC10.ALC_FREQUENCY);
        boolean rated = ALC10.alcGetError(device) == ALC10.ALC_NO_ERROR;
        int refreshHz = answered ? Math.max(0, refresh) : 0;
        long pauseFade = rated ? PauseFade.nanos(AL10.alGetString(AL10.AL_VERSION), frequency, refreshHz) : 0L;
        return new Clock(deviceClock, sourceLatency, startDelay, refreshHz, pauseFade);
    }
}
