package com.nachtraben.soundstage.mixin.client;

import com.nachtraben.soundstage.client.audio.QuietExit;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftExitMixin {

    //? if >=1.21.11 {
    /*@Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
    *///?} else if >=1.20.5 {
    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"))
    //?} else {
    /*@Inject(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    *///?}
    private void soundstage$quietExit(CallbackInfo ci) {
        QuietExit.begin();
    }

    // The window's close button reaches stop() first; the add-ons'
    // own shutdown work must not run with speakers still queued.
    @Inject(method = "stop()V", at = @At("HEAD"))
    private void soundstage$quietStop(CallbackInfo ci) {
        QuietExit.begin();
    }
}
