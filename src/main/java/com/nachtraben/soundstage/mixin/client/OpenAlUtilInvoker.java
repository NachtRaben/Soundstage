package com.nachtraben.soundstage.mixin.client;

import com.mojang.blaze3d.audio.OpenAlUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import javax.sound.sampled.AudioFormat;

// The game's format check is package-private before 26.2.
@Mixin(OpenAlUtil.class)
public interface OpenAlUtilInvoker {
    @Invoker("audioFormatToOpenAl")
    static int soundstage$audioFormatToOpenAl(AudioFormat format) {
        throw new AssertionError();
    }
}
