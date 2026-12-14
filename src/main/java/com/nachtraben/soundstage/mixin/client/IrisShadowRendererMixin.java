package com.nachtraben.soundstage.mixin.client;

import com.nachtraben.soundstage.client.render.StaticMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shadows.ShadowRenderer", remap = false)
public abstract class IrisShadowRendererMixin {
    // Once Iris's shadow pass has its entities and block entities and before it draws them: the batched source's
    // readyUp up to 1.21.1, the block entities' submit from 1.21.11. Not required: without it the shadow pass replays.
    @Inject(method = "renderShadows", require = 0, at = {
            @At(value = "INVOKE",
                    target = "Lnet/irisshaders/batchedentityrendering/impl/FullyBufferedMultiBufferSource;readyUp()V"),
            @At(value = "INVOKE", target = "Lnet/irisshaders/iris/shadows/ShadowRenderer;renderBlockEntities",
                    shift = At.Shift.AFTER)})
    private void soundstage$shadowBlockEntitiesIn(CallbackInfo ci) {
        StaticMesh.flushShadowPass();
    }
}
