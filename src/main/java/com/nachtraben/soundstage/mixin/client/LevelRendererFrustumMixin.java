package com.nachtraben.soundstage.mixin.client;

//? if >=26.1 {
/*import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererFrustumMixin {
}
*///?} else if >=1.21.11 {
/*import com.nachtraben.soundstage.client.render.ViewFrustum;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererFrustumMixin {
    // The frame's frustum lives only in a local here; without it the speakers drawn beyond their block stay drawn.
    @Inject(method = "prepareCullFrustum", require = 0, at = @At("RETURN"))
    private void soundstage$frustum(CallbackInfoReturnable<Frustum> cir) {
        ViewFrustum.prepared(cir.getReturnValue());
    }
}
*///?} else {
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelRendererFrustumMixin {
    @Accessor("cullingFrustum")
    Frustum soundstage$cullingFrustum();
}
//?}
