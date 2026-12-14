package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

// A textured quad drawn over a display with the caption's program: a caption page, or one part of a picture subtitle.
// Its corners run x0 to x1 and y0 to y1 in the pose's units; v0 is the texture's row at y0, v1 at y1.
public record Overprint(ResourceLocation texture, float x0, float y0, float x1, float y1, float u0, float v0, float u1,
                        float v1) {
    static void draw(Matrix4f matrix, VertexConsumer consumer, Overprint quad, int argb) {
        int light = RenderLight.FULL_BRIGHT;
        consumer.addVertex(matrix, quad.x0, quad.y0, 0f).setColor(argb).setUv(quad.u0, quad.v0).setLight(light);
        consumer.addVertex(matrix, quad.x1, quad.y0, 0f).setColor(argb).setUv(quad.u1, quad.v0).setLight(light);
        consumer.addVertex(matrix, quad.x1, quad.y1, 0f).setColor(argb).setUv(quad.u1, quad.v1).setLight(light);
        consumer.addVertex(matrix, quad.x0, quad.y1, 0f).setColor(argb).setUv(quad.u0, quad.v1).setLight(light);
    }
}
