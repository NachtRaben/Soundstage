package com.nachtraben.soundstage.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.audio.Library;
import com.nachtraben.soundstage.client.ClientLifetimes;
import com.nachtraben.soundstage.client.audio.StreamingSlots;
import com.nachtraben.soundstage.core.acoustics.data.AcousticsData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if <1.21.11 {
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.nachtraben.soundstage.core.ContextAttributes;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;
//?}

@Mixin(Library.class)
public class LibraryMixin {

    // Vanilla allows at most 8 streaming sources; a large build of speakers needs more (voices.streaming_pool). The
    // static pool always keeps at least half of the device's sources.
    @Unique
    private int soundstage$deviceSources;

    @ModifyExpressionValue(method = "init",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/audio/Library;getChannelCount()I"))
    private int soundstage$readDeviceSources(int sources) {
        soundstage$deviceSources = sources;
        return sources;
    }

    @ModifyExpressionValue(method = "init",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(III)I", ordinal = 0))
    private int soundstage$raiseStreamingPool(int original) {
        int streaming = Math.max(original, Math.min(AcousticsData.current().voices().streamingPool(),
                soundstage$deviceSources / 2));
        StreamingSlots.pool(streaming);
        return streaming;
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void soundstage$engineStarted(CallbackInfo ci) {
        ClientLifetimes.SOUND_ENGINE.run(ClientLifetimes.EnginePhase.STARTED, (Library) (Object) this);
    }

    // The second pool asked is the streaming one; a speaker the engine had no slot for may be voiced again.
    @ModifyExpressionValue(method = "releaseChannel", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/audio/Library$ChannelPool;release(Lcom/mojang/blaze3d/audio/Channel;)Z",
            ordinal = 1))
    private boolean soundstage$streamingSlotFreed(boolean released) {
        if (released) StreamingSlots.freed();
        return released;
    }

    //? if <1.21.11 {
    private static final int ALC_NUM_HRTF_SPECIFIERS_SOFT = 0x1994;

    // A wrap, so another mod's change to the same list (extra auxiliary sends) composes with this one.
    @WrapOperation(method = "init", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/openal/ALC10;alcCreateContext(JLjava/nio/IntBuffer;)J"))
    private long soundstage$requestHrtfAndLimiter(long device, IntBuffer incoming, Operation<Long> original,
            @Local(argsOnly = true) boolean enableHrtf) {
        // Read first: another mod's list may sit in released stack memory that the calls below reuse.
        int[] incomingPairs = new int[incoming == null ? 0 : incoming.remaining()];
        if (incoming != null) {
            incoming.duplicate().get(incomingPairs);
        }
        boolean offered = ALC10.alcGetInteger(device, ALC_NUM_HRTF_SPECIFIERS_SOFT) > 0;
        boolean hrtf = enableHrtf && ALC10.alcIsExtensionPresent(device, "ALC_SOFT_HRTF");
        int[] merged = ContextAttributes.merge(incomingPairs, offered, hrtf);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer attributes = stack.mallocInt(merged.length);
            attributes.put(merged).flip();
            return original.call(device, attributes);
        }
    }
    //?}
}
