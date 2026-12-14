package com.nachtraben.soundstage.mixin.client;

//? if >=26.2 && <26.3 {
/*import com.nachtraben.soundstage.client.render.StaticMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PreparedFrame")
public abstract class FeatureFrameQueueMixin {
    // The main pass draws the translucent features here, before translucent terrain, so a banner's pattern lies under
    // the glows and water over them; not required, as the end of the level draws them otherwise.
    @Inject(method = "executeTranslucent", require = 0, at = @At("RETURN"))
    private void soundstage$glows(CallbackInfo ci) {
        StaticMesh.flushBlended();
    }
}
*///?} else {
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
public abstract class FeatureFrameQueueMixin {
}
//?}
