package com.nachtraben.soundstage.mixin.client;

import com.nachtraben.soundstage.client.video.ScreenTouch;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// A right-click on a station page's button presses it and goes no further, so no use reaches the server for it.
@Mixin(Minecraft.class)
public class ScreenTouchMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void soundstage$pressPage(CallbackInfo ci) {
        if (ScreenTouch.press()) ci.cancel();
    }
}
