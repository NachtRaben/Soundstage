package com.nachtraben.soundstage.client.video;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.armadeus.armalib.ui.StreamingTexture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.nachtraben.soundstage.client.render.IrisCompat;
import com.nachtraben.soundstage.client.render.SoundstageRenderTypes;
import com.mojang.blaze3d.pipeline.RenderPipeline;

import java.util.function.Supplier;
*///?} else {
import dev.armadeus.armalib.render.ScreenPass;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
//?}
//? if >=26.2 {
/*import java.util.Optional;
*///?} else if >=1.21.11 {
/*import java.util.OptionalInt;
*///?}

public final class GpuCompose {
    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");

    private static boolean failed;

    private GpuCompose() {
    }

    public static boolean available() {
        if (failed) return false;
        //? if >=1.21.11 {
        /*return SoundstageRenderTypes.cardReady();
        *///?} else {
        return programs();
        //?}
    }

    private enum Pass {
        BLOOM("card_bloom", "Base", "Params"),
        CARD("card_compose", "Base", "Bloom", "Layers", "Params"),
        PICTURE("video_picture", "Planes", "Params");

        final String shader;
        final String[] samplers;

        Pass(String shader, String... samplers) {
            this.shader = shader;
            this.samplers = samplers;
        }
    }

    public static void bloom(VideoTexture scene, VideoTexture params, VideoTexture target) {
        run(Pass.BLOOM, target, scene, params);
    }

    public static void compose(VideoTexture base, VideoTexture bloom, StreamingTexture layers, VideoTexture params,
                               VideoTexture target) {
        run(Pass.CARD, target, base, bloom, layers, params);
    }

    public static void picture(VideoTexture planes, VideoTexture params, VideoTexture target) {
        run(Pass.PICTURE, target, planes, params);
    }

    static final String[] SCENE_SAMPLERS = {"Data", "Background", "Params"};
    private static final Map<String, String> SCENE_SHADERS = new LinkedHashMap<>();
    private static final Set<String> SCENE_FAILED = new HashSet<>();

    public static boolean validShader(String id) {
        return id != null && id.matches("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}") && !id.contains("..");
    }

    public static synchronized void registerSceneShader(String id) {
        if (validShader(id)) SCENE_SHADERS.putIfAbsent(id, id);
    }

    public static String[] sceneSamplers() {
        return SCENE_SAMPLERS.clone();
    }

    public static synchronized List<String> sceneShaders() {
        return List.copyOf(SCENE_SHADERS.keySet());
    }

    public static synchronized boolean sceneShaderKnown(String id) {
        return SCENE_SHADERS.containsKey(id);
    }

    public static void scene(String shader, VideoTexture data, VideoTexture background, VideoTexture params,
                             VideoTexture target) {
        if (SCENE_FAILED.contains(shader) || !sceneShaderKnown(shader)) return;
        runScene(shader, target, data, background, params);
    }

    private static void sceneFailed(String shader, Throwable t) {
        if (SCENE_FAILED.add(shader)) {
            LOGGER.warn("the visualizer shader {} could not be drawn; its scenes show only their labels",
                    shader, t);
        }
    }

    private static void fail(Throwable t) {
        failed = true;
        LOGGER.warn("drawing pictures on the GPU failed; displays show the now-playing card's still "
                + "layers until the game's resources are reloaded", t);
    }

    // True from a failed draw until the next reload: no picture can be shown, so none is worth receiving.
    public static boolean broken() {
        return failed;
    }

    // Render thread, at a reload: the programs are built again from the reloaded resources, so pictures and the
    // scenes a failed draw stopped are tried on the GPU again.
    public static void retry() {
        failed = false;
        SCENE_FAILED.clear();
        //? if <1.21.11 {
        deletePrograms();
        //?}
    }

    //? if >=1.21.11 {
    /*private static final Supplier<String> LABEL = () -> "soundstage picture";

    private static void run(Pass kind, VideoTexture target, StreamingTexture... inputs) {
        RenderPipeline pipeline = switch (kind) {
            case BLOOM -> SoundstageRenderTypes.CARD_BLOOM_PIPELINE;
            case CARD -> SoundstageRenderTypes.CARD_COMPOSE_PIPELINE;
            case PICTURE -> SoundstageRenderTypes.VIDEO_PICTURE_PIPELINE;
        };
        try {
            draw(pipeline, kind.samplers, target, inputs);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void runScene(String shader, VideoTexture target, VideoTexture... inputs) {
        RenderPipeline pipeline = SoundstageRenderTypes.scenePipeline(shader);
        if (pipeline == null || !SoundstageRenderTypes.scenePipelineReady(shader)) return;
        try {
            draw(pipeline, SCENE_SAMPLERS, target, inputs);
        } catch (RuntimeException e) {
            sceneFailed(shader, e);
        }
    }

    private static void draw(RenderPipeline pipeline, String[] names, VideoTexture target, StreamingTexture... inputs) {
        RenderSystem.assertOnRenderThread();
        boolean bypass = IrisCompat.beginBypass();
        try {
            //? if >=26.3 {
            /^com.mojang.blaze3d.pipeline.CompiledRenderPipeline compiled =
                    RenderSystem.getCompiledPipelineNullable(pipeline);
            if (compiled == null) return;
            ^///?}
            CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            //? if >=26.2 {
            /^try (RenderPass pass = encoder.createRenderPass(LABEL, target.levelView(0), Optional.empty())) {
            ^///?} else {
            try (RenderPass pass = encoder.createRenderPass(LABEL, target.levelView(0), OptionalInt.empty())) {
            //?}
                //? if >=26.3 {
                /^pass.setPipeline(compiled);
                for (int i = 0; i < names.length; i++) pass.setUniform(names[i], inputs[i].view(), nearest);
                pass.draw(3, 1, 0, 0);
                ^///?} else if >=26.2 {
                /^pass.setPipeline(pipeline);
                for (int i = 0; i < names.length; i++) pass.bindTexture(names[i], inputs[i].view(), nearest);
                pass.draw(3, 1, 0, 0);
                ^///?} else {
                pass.setPipeline(pipeline);
                for (int i = 0; i < names.length; i++) pass.bindTexture(names[i], inputs[i].view(), nearest);
                pass.draw(0, 3);
                //?}
            }
        } finally {
            IrisCompat.endBypass(bypass);
        }
    }
    *///?} else {
    private static final ResourceLocation VERTEX = shaderFile("soundstage", "video_mip.vsh");

    private static int[] programs;

    private static ResourceLocation shaderFile(String namespace, String name) {
        return ResourceLocation.fromNamespaceAndPath(namespace, "shaders/core/" + name);
    }

    private static boolean programs() {
        if (programs != null) return true;
        if (failed) return false;
        RenderSystem.assertOnRenderThread();
        int[] built = new int[Pass.values().length];
        try {
            for (Pass pass : Pass.values()) {
                built[pass.ordinal()] = ScreenPass.compile(VERTEX, shaderFile("soundstage", pass.shader + ".fsh"),
                        pass.samplers);
            }
            programs = built;
            LOGGER.info("pictures and the now-playing card are drawn on the GPU");
            return true;
        } catch (RuntimeException e) {
            for (int id : built) ScreenPass.delete(id);
            fail(e);
            return false;
        }
    }

    private static final Map<String, Integer> SCENE_PROGRAMS = new HashMap<>();

    private static int sceneProgram(String shader) {
        Integer known = SCENE_PROGRAMS.get(shader);
        if (known != null) return known;
        int id;
        try {
            int colon = shader.indexOf(':');
            ResourceLocation fragment = shaderFile(shader.substring(0, colon), shader.substring(colon + 1) + ".fsh");
            id = ScreenPass.compile(VERTEX, fragment, SCENE_SAMPLERS);
        } catch (RuntimeException e) {
            sceneFailed(shader, e);
            id = 0;
        }
        SCENE_PROGRAMS.put(shader, id);
        return id;
    }

    private static void deletePrograms() {
        if (programs != null) {
            for (int id : programs) ScreenPass.delete(id);
            programs = null;
        }
        for (int id : SCENE_PROGRAMS.values()) {
            if (id != 0) ScreenPass.delete(id);
        }
        SCENE_PROGRAMS.clear();
    }

    private static void run(Pass kind, VideoTexture target, StreamingTexture... inputs) {
        RenderSystem.assertOnRenderThread();
        if (failed || !programs()) return;
        try {
            draw(programs[kind.ordinal()], target, inputs);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void runScene(String shader, VideoTexture target, VideoTexture... inputs) {
        RenderSystem.assertOnRenderThread();
        if (failed || !programs()) return;
        int program = sceneProgram(shader);
        if (program == 0) return;
        try {
            draw(program, target, inputs);
        } catch (RuntimeException e) {
            sceneFailed(shader, e);
        }
    }

    private static void draw(int program, VideoTexture target, StreamingTexture... inputs) {
        int[] textures = new int[inputs.length];
        for (int i = 0; i < inputs.length; i++) textures[i] = inputs[i].glName();
        ScreenPass.draw(program, target.framebuffer(), target.width(), target.height(), textures);
    }
    //?}
}
