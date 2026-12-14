package com.nachtraben.soundstage.client.render;

//? if >=26.2 {
/*import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.joml.Matrix4fStack;
*///?} else if >=1.21.11 {
/*import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4fStack;
*///?} else if <1.21.11 {
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.AbstractTexture;
//? if >=1.21 {
import org.joml.Matrix4fStack;
//?}
import org.lwjgl.opengl.GL11;
//?}
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class ScreenOverlay {

    private record Picture(ResourceLocation texture, float[] xyz, float[] uv, int[] light) {}

    private record Painted(Matrix4f matrix, Overprint quad, int argb) {}

    private static final int MAX_PENDING = 4096;

    private static final FrameQueue<Painted> PENDING_PAINTED = new FrameQueue<>(MAX_PENDING);

    private static final FrameQueue<Picture> PENDING = new FrameQueue<>(MAX_PENDING);

    // A display's blocks share one picture, so its quads are drawn together as one draw, not one each.
    private static final Comparator<Picture> BY_TEXTURE = Comparator.comparing(Picture::texture);

    private ScreenOverlay() {
    }

    public static boolean active() {
        return IrisCompat.isShaderPackInUse() && !IrisCompat.isRenderingShadows();
    }

    public static boolean ownsCaptions() {
        return IrisCompat.isShaderPackInUse();
    }

    //? if >=26.2 {
    /*private static StagedVertexBuffer staged;
    private static final List<net.minecraft.client.renderer.RenderType> STAGED_TYPES = new ArrayList<>();
    private static final List<StagedVertexBuffer.Draw> STAGED_DRAWS = new ArrayList<>();

    private static StagedVertexBuffer.Draw stage(net.minecraft.client.renderer.RenderType type) {
        StagedVertexBuffer.Draw draw = staged.appendDraw(type.format(), type.primitiveTopology());
        STAGED_TYPES.add(type);
        STAGED_DRAWS.add(draw);
        return draw;
    }
    *///?}

    static void record(ResourceLocation texture, float[] xyz, float[] uv, int[] light) {
        if (!PENDING.full()) PENDING.add(new Picture(texture, xyz, uv, light));
    }

    static void recordCaption(Matrix4f matrix, Overprint quad, int argb) {
        if (!PENDING_PAINTED.full()) PENDING_PAINTED.add(new Painted(matrix, quad, argb));
    }

    public static void drawAfterLevel(Matrix4f modelView, Matrix4f projection) {
        if (PENDING.isEmpty() && PENDING_PAINTED.isEmpty()) return;
        PENDING.sort(BY_TEXTURE);
        //? if >=26.2 {
        /*Minecraft mc = Minecraft.getInstance();
        if (staged == null) staged = new StagedVertexBuffer(() -> "Soundstage screen overlay", 1 << 16);
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        try {
            stack.set(modelView);
            ResourceLocation batched = null;
            VertexConsumer consumer = null;
            for (Picture picture : PENDING) {
                if (!picture.texture().equals(batched)) {
                    batched = picture.texture();
                    consumer = staged.getVertexBuilder(stage(SoundstageRenderTypes.screenOverlay(batched)));
                }
                corners(consumer, picture);
            }
            for (Painted caption : PENDING_PAINTED) {
                Overprint.draw(caption.matrix(), staged.getVertexBuilder(
                        stage(SoundstageRenderTypes.caption(caption.quad().texture()))), caption.quad(),
                        caption.argb());
            }
            staged.upload();
            for (int i = 0; i < STAGED_DRAWS.size(); i++) {
                StagedVertexBuffer.ExecuteInfo info = staged.getExecuteInfo(STAGED_DRAWS.get(i));
                if (info == null) continue;
                //? if >=26.3 {
                /^var target = mc.gameRenderer.mainRenderTarget();
                var prepared = STAGED_TYPES.get(i).prepare();
                try (var pass = RenderSystem.getDevice().createCommandEncoder()
                        .createRenderPass(() -> "Soundstage screen overlay",
                        target.getColorTextureView(), java.util.Optional.empty(),
                        target.hasDepth() ? target.getDepthTextureView() : null, java.util.OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    prepared.drawFromBuffer(info, pass);
                }
                ^///?} else {
                STAGED_TYPES.get(i).prepare().drawFromBuffer(info);
                //?}
            }
        } finally {
            STAGED_TYPES.clear();
            STAGED_DRAWS.clear();
            staged.endFrame();
            PENDING.clear();
            PENDING_PAINTED.clear();
            stack.popMatrix();
        }
        *///?} else if >=1.21.11 {
        /*Minecraft mc = Minecraft.getInstance();
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        try {
            stack.set(modelView);
            ResourceLocation batched = null;
            BufferBuilder builder = null;
            for (Picture picture : PENDING) {
                if (!picture.texture().equals(batched)) {
                    if (builder != null) SoundstageRenderTypes.screenOverlay(batched).draw(builder.buildOrThrow());
                    batched = picture.texture();
                    builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                }
                corners(builder, picture);
            }
            if (builder != null) SoundstageRenderTypes.screenOverlay(batched).draw(builder.buildOrThrow());
            if (!PENDING_PAINTED.isEmpty()) {
                MultiBufferSource.BufferSource text = mc.renderBuffers().bufferSource();
                for (Painted caption : PENDING_PAINTED) {
                    Overprint.draw(caption.matrix(),
                            text.getBuffer(SoundstageRenderTypes.caption(caption.quad().texture())),
                            caption.quad(), caption.argb());
                }
                text.endBatch();
            }
        } finally {
            PENDING.clear();
            PENDING_PAINTED.clear();
            stack.popMatrix();
        }
        *///?} else {

        Minecraft mc = Minecraft.getInstance();
        //? if >=1.21 {
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        //?} else {
        /*com.mojang.blaze3d.vertex.PoseStack stack = RenderSystem.getModelViewStack();
        *///?}
        RenderSystem.backupProjectionMatrix();
        //? if >=1.21 {
        stack.pushMatrix();
        //?} else {
        /*stack.pushPose();
        *///?}
        try {
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            //? if >=1.21 {
            stack.set(modelView);
            //?} else {
            /*stack.last().pose().identity();
            *///?}
            RenderSystem.applyModelViewMatrix();
            mc.getMainRenderTarget().bindWrite(true);

            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.enableCull();
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-1f, -4f);
            RenderSystem.setShader(SoundstageRenderTypes::videoShader);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            FogRenderer.setupNoFog();

            List<Picture> pictures = SoundstageRenderTypes.videoEdgesReady() ? PENDING : List.of();
            for (int first = 0; first < pictures.size(); ) {
                ResourceLocation batched = pictures.get(first).texture();
                AbstractTexture texture = mc.getTextureManager().getTexture(batched);
                RenderSystem.setShaderTexture(0, batched);
                texture.setFilter(true, true);
                int end = first;
                while (end < pictures.size() && pictures.get(end).texture().equals(batched)) end++;
                //? if >=1.21 {
                BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,
                        DefaultVertexFormat.BLOCK);
                for (int i = first; i < end; i++) corners(builder, pictures.get(i));
                BufferUploader.drawWithShader(builder.buildOrThrow());
                //?} else {
                /*BufferBuilder builder = Tesselator.getInstance().getBuilder();
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                for (int p = first; p < end; p++) {
                    float[] xyz = pictures.get(p).xyz();
                    float[] uv = pictures.get(p).uv();
                    int[] light = pictures.get(p).light();
                    for (int i = 0; i < 4; i++) {
                        builder.vertex(xyz[i * 3], xyz[i * 3 + 1], xyz[i * 3 + 2]).color(255, 255, 255, 255)
                                .uv(uv[i * 2], uv[i * 2 + 1]).uv2(light[i]).normal(0f, 0f, 1f).endVertex();
                    }
                }
                BufferUploader.drawWithShader(builder.end());
                *///?}
                first = end;
            }

            if (!PENDING_PAINTED.isEmpty()) {
                RenderSystem.polygonOffset(0f, 0f);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                MultiBufferSource.BufferSource textBuffer = mc.renderBuffers().bufferSource();
                for (Painted caption : PENDING_PAINTED) {
                    //? if <1.21 {
                    /*var quad = com.mojang.blaze3d.vertex.VertexConsumer.of(
                            textBuffer.getBuffer(SoundstageRenderTypes.caption(caption.quad().texture())));
                    Overprint.draw(caption.matrix(), quad, caption.quad(), caption.argb());
                    quad.finish();
                    *///?} else {
                    Overprint.draw(caption.matrix(),
                            textBuffer.getBuffer(SoundstageRenderTypes.caption(caption.quad().texture())),
                            caption.quad(), caption.argb());
                    //?}
                }
                textBuffer.endBatch();
                RenderSystem.disableBlend();
                RenderSystem.polygonOffset(-1f, -4f);
            }
        } finally {
            PENDING.clear();
            PENDING_PAINTED.clear();
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
            //? if >=1.21 {
            stack.popMatrix();
            //?} else {
            /*stack.popPose();
            *///?}
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
        //?}
    }

    //? if >=1.21 {
    private static void corners(VertexConsumer consumer, Picture picture) {
        float[] xyz = picture.xyz();
        float[] uv = picture.uv();
        int[] light = picture.light();
        for (int i = 0; i < 4; i++) {
            consumer.addVertex(xyz[i * 3], xyz[i * 3 + 1], xyz[i * 3 + 2]).setColor(-1).setUv(uv[i * 2], uv[i * 2 + 1])
                    .setLight(light[i]).setNormal(0f, 0f, 1f);
        }
    }
    //?}
}
