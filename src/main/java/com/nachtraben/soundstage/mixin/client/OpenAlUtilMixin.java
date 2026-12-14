package com.nachtraben.soundstage.mixin.client;

import com.mojang.blaze3d.audio.OpenAlUtil;
import com.nachtraben.soundstage.client.audio.SpeakerFormat;
import org.lwjgl.openal.EXTFloat32;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.sound.sampled.AudioFormat;

// The game names only 8- and 16-bit formats and throws on any other; a speaker's float stream needs this one too.
@Mixin(OpenAlUtil.class)
public class OpenAlUtilMixin {
    @Inject(method = "audioFormatToOpenAl", at = @At("HEAD"), cancellable = true)
    private static void soundstage$monoFloat(AudioFormat format, CallbackInfoReturnable<Integer> cir) {
        if (SpeakerFormat.isSpeakerFloat(format)) cir.setReturnValue(EXTFloat32.AL_FORMAT_MONO_FLOAT32);
    }
}
