package com.nachtraben.soundstage.engine;

import com.nachtraben.soundstage.core.acoustics.SourceProperties;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.EXTEfx;
import org.lwjgl.openal.EXTSourceRadius;
import org.lwjgl.openal.SOFTDeferredUpdates;

public final class SourceWriter {
    private static final int FALLOFF = 1;
    private static final int RADIUS = 2;
    private static final int CONE = 4;
    private static final int CONE_HF = 8;
    private static final int ALL = FALLOFF | RADIUS | CONE | CONE_HF;

    private SourceWriter() {
    }

    // The sound thread only. Returns what the source now holds, to pass back as `last` next time: a part this
    // cannot write (another mod's model, a missing extension, a cone it doesn't own) stays as `last` had it.
    public static SourceProperties write(int source, SourceProperties next, SourceProperties last, EngineCaps caps,
                                         boolean ownsCone) {
        if (next.equals(last)) return last;
        // Every part that differs is one this cannot write: nothing to defer, flush or check.
        if (last != null && (~unchanged(next, last) & writable(caps, ownsCone)) == 0) return last;
        int done = apply(source, next, last, caps, ownsCone);
        // A pending error would fail the game's next Channel.create(), which checks right after alGenSources.
        AL10.alGetError();
        if (done == ALL) return next;
        SourceProperties base = last != null ? last : SourceProperties.vanilla(next.range());
        return held(base, next, done);
    }

    // The sound thread. Soundstage's stream takes the air's treble loss itself, so the engine's own air absorption,
    // which another mod may switch on, would count it twice.
    public static void noAirAbsorption(int source, EngineCaps caps) {
        if (!caps.efx()) return;
        AL10.alSourcef(source, EXTEfx.AL_AIR_ABSORPTION_FACTOR, 0.0f);
        AL10.alGetError();
    }

    private static int apply(int source, SourceProperties next, SourceProperties last, EngineCaps caps,
                             boolean ownsCone) {
        int done = unchanged(next, last);
        int writable = writable(caps, ownsCone);
        // Deferred, the mixer sees the whole change at once, never a model with the old distances. The deferral is one
        // flag for the whole context, so a batch another mod has open is left for it to process.
        boolean defer = caps.deferredUpdates() && !AL10.alGetBoolean(SOFTDeferredUpdates.AL_DEFERRED_UPDATES_SOFT);
        if (defer) SOFTDeferredUpdates.alDeferUpdatesSOFT();
        try {
            if ((done & FALLOFF) == 0 && (writable & FALLOFF) != 0 && writeFalloff(source, next)) done |= FALLOFF;
            if ((done & RADIUS) == 0 && (writable & RADIUS) != 0) {
                AL10.alSourcef(source, EXTSourceRadius.AL_SOURCE_RADIUS, next.radius());
                done |= RADIUS;
            }
            if ((done & CONE) == 0 && (writable & CONE) != 0) {
                writeCone(source, next);
                done |= CONE;
            }
            if ((done & CONE_HF) == 0 && (writable & CONE_HF) != 0) {
                AL10.alSourcef(source, EXTEfx.AL_CONE_OUTER_GAINHF, next.coneOuterGainHf());
                done |= CONE_HF;
            }
            return done;
        } finally {
            if (defer) SOFTDeferredUpdates.alProcessUpdatesSOFT();
        }
    }

    // A foreign distance model is found only by reading the source, so it is not counted here.
    private static int writable(EngineCaps caps, boolean ownsCone) {
        return (caps.sourceDistanceModel() ? FALLOFF : 0) | (caps.sourceRadius() ? RADIUS : 0)
                | (ownsCone ? CONE : 0) | (ownsCone && caps.efx() ? CONE_HF : 0);
    }

    // The parts `next` shares with `last` need no write: the source holds them already.
    private static int unchanged(SourceProperties next, SourceProperties last) {
        return (next.sameFalloff(last) ? FALLOFF : 0) | (next.sameRadius(last) ? RADIUS : 0)
                | (next.sameCone(last) ? CONE : 0) | (next.sameConeHf(last) ? CONE_HF : 0);
    }

    private static boolean writeFalloff(int source, SourceProperties next) {
        int held = AL10.alGetSourcei(source, AL10.AL_DISTANCE_MODEL);
        // A model another mod put on this source stays: only the game's linear one, or ours, is replaced.
        if (held != AL11.AL_LINEAR_DISTANCE && held != AL11.AL_EXPONENT_DISTANCE_CLAMPED) return false;
        if (next.falloff() != SourceProperties.Falloff.EXPONENT) {
            // The game's linear model keeps the reference distance the source was made with, which another mod
            // may have set: writing 0 would undo it. Our exponent model goes only with a fresh source.
            if (held != AL11.AL_LINEAR_DISTANCE) return false;
            AL10.alSourcef(source, AL10.AL_MAX_DISTANCE, next.range());
            return true;
        }
        // The distances first, so a source that is playing never has one model with the other's distances.
        AL10.alSourcef(source, AL10.AL_REFERENCE_DISTANCE, next.referenceDistance());
        AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, next.exponent());
        AL10.alSourcef(source, AL10.AL_MAX_DISTANCE, next.range());
        AL10.alSourcei(source, AL10.AL_DISTANCE_MODEL, AL11.AL_EXPONENT_DISTANCE_CLAMPED);
        return true;
    }

    private static void writeCone(int source, SourceProperties next) {
        AL10.alSource3f(source, AL10.AL_DIRECTION, next.dirX(), next.dirY(), next.dirZ());
        AL10.alSourcef(source, AL10.AL_CONE_INNER_ANGLE, next.coneInner());
        AL10.alSourcef(source, AL10.AL_CONE_OUTER_ANGLE, next.coneOuter());
        AL10.alSourcef(source, AL10.AL_CONE_OUTER_GAIN, next.coneOuterGain());
    }

    private static SourceProperties held(SourceProperties base, SourceProperties next, int done) {
        boolean falloff = (done & FALLOFF) != 0;
        boolean radius = (done & RADIUS) != 0;
        boolean cone = (done & CONE) != 0;
        boolean hf = (done & CONE_HF) != 0;
        return new SourceProperties(falloff ? next.falloff() : base.falloff(), falloff ? next.range() : base.range(),
                falloff ? next.referenceDistance() : base.referenceDistance(),
                falloff ? next.exponent() : base.exponent(), radius ? next.radius() : base.radius(),
                cone ? next.dirX() : base.dirX(), cone ? next.dirY() : base.dirY(), cone ? next.dirZ() : base.dirZ(),
                cone ? next.coneInner() : base.coneInner(), cone ? next.coneOuter() : base.coneOuter(),
                cone ? next.coneOuterGain() : base.coneOuterGain(),
                hf ? next.coneOuterGainHf() : base.coneOuterGainHf());
    }
}
