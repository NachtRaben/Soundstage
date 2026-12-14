package com.nachtraben.soundstage.mixin.client;

//? if <1.21.11 {
import com.nachtraben.soundstage.client.render.StaticMesh;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererQueueMixin {
    // Where Iris's buffered source draws its own glows, after all live opaque geometry and the banner sheets; not
    // required, so a renderer another mod rewrote leaves the glows to the end of the level instead.
    @Inject(method = "renderLevel", require = 0, at = @At(value = "CONSTANT", args = "stringValue=translucent",
            shift = At.Shift.AFTER))
    private void soundstage$glows(CallbackInfo ci) {
        StaticMesh.flushBlended();
    }
}
//?} else if <26.1 {
/*import com.nachtraben.soundstage.client.render.StaticMesh;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererQueueMixin {
    // Every block entity has queued its parts and the dispatcher has drawn nothing yet, so live glass comes after
    // them; not required, as the queue gives itself up when this point stops coming.
    @Inject(method = "submitBlockEntities", require = 0, at = @At("RETURN"))
    private void soundstage$opaque(CallbackInfo ci) {
        StaticMesh.flushDeferred();
    }
}
*///?} else if <26.2 {
/*import com.nachtraben.soundstage.client.render.StaticMesh;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererQueueMixin {
    // Reached once a frame after the translucent features are drawn and before translucent terrain, so a banner's
    // pattern lies under the glows and water over them; not required, as the end of the level draws them otherwise.
    @Inject(method = "finalizeGizmoCollection", require = 0, at = @At("HEAD"))
    private void soundstage$glows(CallbackInfo ci) {
        StaticMesh.flushBlended();
    }
}
*///?} else {
/*import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererQueueMixin {
}
*///?}
