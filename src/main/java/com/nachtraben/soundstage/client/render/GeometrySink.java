package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.state.BlockState;

public interface GeometrySink {

    void emit(RenderType type, Emitter body);

    void emitBlockModel(RenderType type, BlockState state,
                        int packedLight, int packedOverlay);

    // Whether a cached draw may wait for the level's flush; one outside the level (an item in a screen) may not.
    default boolean levelQueued() {
        return true;
    }

    // Whether glows and glass are left out here, as they are from a shader pack's shadow map.
    default boolean dropsBlended() {
        return false;
    }

    // From 1.21.11 an emitter is the collector's own renderer, so a submit hands it over without wrapping it.
    @FunctionalInterface
    //? if >=1.21.11 {
    /*interface Emitter extends net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer {
        void accept(PoseStack.Pose pose, VertexConsumer consumer);

        @Override
        default void render(PoseStack.Pose pose, VertexConsumer consumer) {
            accept(pose, consumer);
        }
    }
    *///?} else {
    interface Emitter {
        void accept(PoseStack.Pose pose, VertexConsumer consumer);
    }
    //?}
}
