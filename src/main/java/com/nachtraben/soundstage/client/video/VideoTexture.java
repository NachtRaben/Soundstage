package com.nachtraben.soundstage.client.video;

import dev.armadeus.armalib.platform.client.render.RenderBackend;
import dev.armadeus.armalib.ui.StreamingTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL45;

import java.nio.ByteBuffer;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.nachtraben.soundstage.client.render.IrisCompat;
import com.nachtraben.soundstage.client.render.SoundstageRenderTypes;

import java.util.function.Supplier;
*///?}
//? if >=26.2 {
/*import java.util.Optional;
*///?} else if >=1.21.11 {
/*import java.util.OptionalInt;
*///?}

public final class VideoTexture extends StreamingTexture {
    private static final String LABEL = "soundstage video";

    private VideoTexture(String label, boolean mipmapped, Format format) {
        super(label, mipmapped, true, format);
    }

    public static VideoTexture create() {
        return new VideoTexture(LABEL, mipmapsFillable(), Format.RGBA);
    }

    // A picture subtitle's texture: drawn small on a distant display, so its smaller levels are made on the GPU too.
    public static VideoTexture subtitle() {
        return new VideoTexture("soundstage subtitle picture", mipmapsFillable(), Format.RGBA);
    }

    // Render thread: the manager closes a registered texture; a texture registered again under its name stays.
    static void unregister(ResourceLocation id, VideoTexture texture) {
        TextureManager manager = Minecraft.getInstance().getTextureManager();
        //? if >=1.21.11 {
        /*manager.release(id);
        *///?} else {
        if (manager.getTexture(id, null) == texture) manager.release(id);
        //?}
    }

    public static VideoTexture plain(String label) {
        return new VideoTexture(label, false, Format.RGBA);
    }

    public static VideoTexture plane(String label) {
        return new VideoTexture(label, false, Format.RED);
    }

    private static boolean mipmapsFillable() {
        //? if >=1.21.11 {
        /*return SoundstageRenderTypes.videoMipReady();
        *///?} else {
        return RenderBackend.isOpenGl();
        //?}
    }

    @Override
    public void upload(ByteBuffer pixels, int width, int height) {
        super.upload(pixels, width, height);
        fillMipmaps();
    }

    public void fillMipmaps() {
        if (!mipmapped() || width() == 0) return;
        //? if >=1.21.11 {
        /*fillLevels();
        *///?} else {
        generateMipmaps(glName());
        //?}
    }

    private static void generateMipmaps(int texture) {
        if (texture == 0) return;
        if (GL.getCapabilities().OpenGL45) {
            GL45.glGenerateTextureMipmap(texture);
            return;
        }
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        }
    }

    //? if >=1.21.11 {
    /*private static final Supplier<String> PASS_LABEL = () -> LABEL + " mip level";

    private void fillLevels() {
        boolean bypass = IrisCompat.beginBypass();
        try {
            fillLevelsBypassed();
        } finally {
            IrisCompat.endBypass(bypass);
        }
    }

    private void fillLevelsBypassed() {
        //? if >=26.3 {
        /^com.mojang.blaze3d.pipeline.CompiledRenderPipeline pipeline =
                RenderSystem.getCompiledPipelineNullable(SoundstageRenderTypes.VIDEO_MIP_PIPELINE);
        if (pipeline == null) return;
        ^///?}
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        int levels = mipLevels(width(), height());
        for (int level = 1; level < levels; level++) {
            //? if >=26.2 {
            /^try (RenderPass pass = encoder.createRenderPass(PASS_LABEL, levelView(level), Optional.empty())) {
            ^///?} else {
            try (RenderPass pass = encoder.createRenderPass(PASS_LABEL, levelView(level), OptionalInt.empty())) {
            //?}
                //? if >=26.3 {
                /^pass.setPipeline(pipeline);
                pass.setUniform("InSampler", levelView(level - 1), linear);
                pass.draw(3, 1, 0, 0);
                ^///?} else if >=26.2 {
                /^pass.setPipeline(SoundstageRenderTypes.VIDEO_MIP_PIPELINE);
                pass.bindTexture("InSampler", levelView(level - 1), linear);
                pass.draw(3, 1, 0, 0);
                ^///?} else {
                pass.setPipeline(SoundstageRenderTypes.VIDEO_MIP_PIPELINE);
                pass.bindTexture("InSampler", levelView(level - 1), linear);
                pass.draw(0, 3);
                //?}
            }
        }
    }
    *///?}
}
