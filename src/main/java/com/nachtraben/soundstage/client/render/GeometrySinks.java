package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.armadeus.armalib.render.DrawTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.state.BlockState;

public final class GeometrySinks {

    private GeometrySinks() {}

    public static GeometrySink of(PoseStack poseStack, DrawTarget target) {
        return of(poseStack, target, true);
    }

    // Every block entity in a frame draws with one pose stack and one set of buffers, so they share one sink.
    private record Shared(PoseStack poseStack, Object buffers, boolean levelQueued, GeometrySink sink) {}

    private static Shared shared;

    public static GeometrySink of(PoseStack poseStack, DrawTarget target, boolean levelQueued) {
        //? if >=1.21.11 {
        /*var buffers = target.collector();
        *///?} else {
        var buffers = target.buffers();
        //?}
        Shared last = shared;
        if (last != null && last.poseStack() == poseStack && last.buffers() == buffers
                && last.levelQueued() == levelQueued) {
            return last.sink();
        }
        //? if >=1.21.11 {
        /*GeometrySink sink = submit(poseStack, buffers, levelQueued);
        *///?} else {
        GeometrySink sink = immediate(poseStack, buffers, levelQueued);
        //?}
        shared = new Shared(poseStack, buffers, levelQueued, sink);
        return sink;
    }

    //? if <1.21.11 {
    private static GeometrySink immediate(PoseStack poseStack,
                                         net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                         boolean levelQueued) {
        return new GeometrySink() {
            @Override
            public boolean levelQueued() {
                return levelQueued;
            }

            // Glows and glass cast no shadow.
            @Override
            public boolean dropsBlended() {
                return IrisCompat.isRenderingShadows();
            }

            @Override
            public void emit(RenderType type, GeometrySink.Emitter body) {
                if (SoundstageRenderTypes.skipsShadowPass(type) && dropsBlended()) return;
                //? if <1.21 {
                /*var consumer = com.mojang.blaze3d.vertex.VertexConsumer.of(bufferSource.getBuffer(type));
                body.accept(poseStack.last(), consumer);
                consumer.finish();
                *///?} else {
                body.accept(poseStack.last(), bufferSource.getBuffer(type));
                //?}
            }

            @Override
            public void emitBlockModel(RenderType type, BlockState state, int packedLight, int packedOverlay) {
                tesselateIntoConsumer(this, type, state, packedLight, packedOverlay);
            }
        };
    }
    //?}

    //? if >=1.21.11 {
    /*private static GeometrySink submit(PoseStack poseStack,
                                        net.minecraft.client.renderer.SubmitNodeCollector collector,
                                        boolean levelQueued) {
        return new GeometrySink() {
            @Override
            public boolean levelQueued() {
                return levelQueued;
            }

            // Glows and glass cast no shadow.
            @Override
            public boolean dropsBlended() {
                return IrisCompat.isRenderingShadows();
            }

            @Override
            public void emit(RenderType type, GeometrySink.Emitter body) {
                if (SoundstageRenderTypes.skipsShadowPass(type) && dropsBlended()) return;
                int order = SoundstageRenderTypes.submitOrder(type);
                (order == 0 ? collector : collector.order(order)).submitCustomGeometry(poseStack, type, body);
            }

            @Override
            public void emitBlockModel(RenderType type, BlockState state, int packedLight, int packedOverlay) {
                tesselateIntoConsumer(this, type, state, packedLight, packedOverlay);
            }
        };
    }
    *///?}

    //? if >=26.1 {
    /*private static final java.util.Map<BlockState, ModelQuads> MODEL_QUADS = new java.util.IdentityHashMap<>();

    // A block state's quads, collected once per model, so a reload that replaces the model collects them again.
    // Each light and overlay has its own record: a submit drawn later in the frame keeps the one it was given.
    private record ModelQuads(net.minecraft.client.renderer.block.dispatch.BlockStateModel model,
                              java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> quads,
                              int light, int overlay, com.mojang.blaze3d.vertex.QuadInstance instance)
            implements GeometrySink.Emitter {
        static ModelQuads of(net.minecraft.client.renderer.block.dispatch.BlockStateModel model, ModelQuads kept,
                             int light, int overlay) {
            var quads = kept != null && kept.model() == model ? kept.quads() : collect(model);
            var instance = new com.mojang.blaze3d.vertex.QuadInstance();
            instance.setLightCoords(light);
            instance.setOverlayCoords(overlay);
            return new ModelQuads(model, quads, light, overlay, instance);
        }

        // Every part's quads in the order they are drawn: each side's in turn, then those on no side.
        private static java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> collect(
                net.minecraft.client.renderer.block.dispatch.BlockStateModel model) {
            var parts = new java.util.ArrayList<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart>();
            model.collectParts(net.minecraft.util.RandomSource.create(42L), parts);
            var quads = new java.util.ArrayList<net.minecraft.client.resources.model.geometry.BakedQuad>();
            for (var part : parts) {
                for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                    quads.addAll(part.getQuads(side));
                }
                quads.addAll(part.getQuads(null));
            }
            return quads;
        }

        @Override
        public void accept(PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer consumer) {
            for (int i = 0, n = quads.size(); i < n; i++) consumer.putBakedQuad(pose, quads.get(i), instance);
        }
    }
    *///?}

    private static void tesselateIntoConsumer(GeometrySink sink, RenderType type, BlockState state,
                                              int packedLight, int packedOverlay) {
        //? if >=26.1 {
        /*var model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
        ModelQuads kept = MODEL_QUADS.get(state);
        if (kept == null || kept.model() != model || kept.light() != packedLight || kept.overlay() != packedOverlay) {
            kept = ModelQuads.of(model, kept, packedLight, packedOverlay);
            MODEL_QUADS.put(state, kept);
        }
        sink.emit(type, kept);
        *///?} else {
        var blockRenderer = Minecraft.getInstance().getBlockRenderer();
        var model = blockRenderer.getBlockModel(state);
        sink.emit(type, (pose, consumer) -> {
            //? if >=1.21.11 {
            /*net.minecraft.client.renderer.block.ModelBlockRenderer.renderModel(
                    pose, consumer, model, 1.0F, 1.0F, 1.0F, packedLight, packedOverlay);
            *///?} else if >=1.21 {
            blockRenderer.getModelRenderer().renderModel(
                    pose, consumer, state, model, 1.0F, 1.0F, 1.0F, packedLight, packedOverlay);
            //?} else {
            /*blockRenderer.getModelRenderer().renderModel(pose,
                    ((com.mojang.blaze3d.vertex.VertexConsumer.Adapter) consumer).unwrap(),
                    state, model, 1.0F, 1.0F, 1.0F, packedLight, packedOverlay);
            *///?}
        });
        //?}
    }

}
