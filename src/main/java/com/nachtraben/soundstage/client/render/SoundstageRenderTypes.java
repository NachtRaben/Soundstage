package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.armadeus.armalib.render.Pipelines;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderTypes;
*///?}

//? if >=1.21.11 {
/*public final class SoundstageRenderTypes {

    private SoundstageRenderTypes() {
        throw new AssertionError("state holder only");
    }
*///?} else {
public final class SoundstageRenderTypes extends RenderType {

    private SoundstageRenderTypes() {
        super(null, null, null, 0, false, false, null, null);
        throw new AssertionError("state holder only");
    }
//?}

    //? if <1.21.11 {
    private static net.minecraft.client.renderer.RenderStateShard.EmptyTextureStateShard glassTextureState(
            ResourceLocation texture) {
        return new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(texture, false, false);
    }
    //?}

    private static final Function<ResourceLocation, RenderType> GLASS =
            Util.memoize(SoundstageRenderTypes::createGlass);

    public static RenderType glass(ResourceLocation texture) {
        return GLASS.apply(texture);
    }

    private static RenderType createGlass(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*RenderPipeline pipeline = GLASS_PIPELINE;
        return Pipelines.renderType("soundstage_glass", RenderSetup.builder(pipeline)
                .withTexture("Sampler0", texture)
                .useLightmap()
                .useOverlay()
                .affectsCrumbling()
                .sortOnUpload()
                .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                //? if >=26.3 {
                /^.setOitPipelines(RenderPipelines.OIT_ENTITY)
                ^///?}
                .createRenderSetup());
        *///?} else {

        return blendedType(create("soundstage_glass",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                1536,
                true,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTextureState(glassTextureState(texture))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(true)));
        //?}
    }

    //? if >=1.21.11 {
    /*private static final RenderPipeline GLASS_PIPELINE = Pipelines.builder(Pipelines.retainedEntitySnippet())
            .location(ResourceLocation.fromNamespaceAndPath("soundstage", "pipeline/glass"))
            .define("ALPHA_CUTOUT", 0.1F)
            .define("PER_FACE_LIGHTING")
            .samplers("Sampler1")
            .blend(BlendFunction.TRANSLUCENT)
            .cull(false)
            .depthTested(false)
            .build();

    // Cached draws are placed by ModelViewMat, so their stages measure fog where it puts a vertex, not at the camera.
    private static final ResourceLocation RETAINED_ENTITY_STAGE =
            Pipelines.spirv(ResourceLocation.fromNamespaceAndPath("armalib_render", "core/retained_entity"));

    private static final RenderPipeline ADDITIVE_EYES_PIPELINE = additiveEyesPipeline("pipeline/additive_eyes");

    private static RenderPipeline additiveEyesPipeline(String path) {
        return Pipelines.builder(Pipelines.matricesFogSnippet())
                .location(ResourceLocation.fromNamespaceAndPath("soundstage", path))
                .vertexShader(RETAINED_ENTITY_STAGE)
                .fragmentShader("core/entity")
                .define("EMISSIVE")
                .define("NO_OVERLAY")
                .define("NO_CARDINAL_LIGHTING")
                .samplers("Sampler0")
                .blend(BlendFunction.ADDITIVE)
                .depthTested(false)
                .quads(DefaultVertexFormat.NEW_ENTITY)
                .build();
    }

    //? if >=26.3 {
    /^private static final net.minecraft.client.renderer.oit.OitPipelineSet ADDITIVE_EYES_OIT =
            net.minecraft.client.renderer.oit.OitPipelineSet.builder("soundstage_additive_eyes",
                    RenderPipeline.builder(Pipelines.matricesFogSnippet())
                            .withVertexShader(RETAINED_ENTITY_STAGE)
                            .withFragmentShader("core/entity")
                            .withShaderDefine("EMISSIVE")
                            .withShaderDefine("NO_OVERLAY")
                            .withShaderDefine("NO_CARDINAL_LIGHTING")
                            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER0)
                            .withVertexBinding(0, DefaultVertexFormat.NEW_ENTITY)
                            .withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.QUADS)
                            .withShaderDefine("OIT_ADDITIVE"))
                    .build();
    ^///?}

    private static final java.util.function.Function<ResourceLocation, RenderType> ADDITIVE_EYES =
            net.minecraft.Util.memoize(texture -> Pipelines.renderType("soundstage_eyes",
                    RenderSetup.builder(ADDITIVE_EYES_PIPELINE).withTexture("Sampler0", texture).sortOnUpload()
                            //? if >=26.3 {
                            /^.setOitPipelines(ADDITIVE_EYES_OIT)
                            ^///?}
                            .createRenderSetup()));

    private static final RenderPipeline RETAINED_CUTOUT_PIPELINE =
            Pipelines.builder(Pipelines.retainedEntitySnippet())
                    .location(ResourceLocation.fromNamespaceAndPath("soundstage", "pipeline/retained_cutout"))
                    .define("ALPHA_CUTOUT", 0.1F)
                    .define("PER_FACE_LIGHTING")
                    .samplers("Sampler1")
                    .cull(false)
                    .build();

    private static final RenderPipeline RETAINED_SOLID_PIPELINE =
            Pipelines.builder(Pipelines.retainedEntitySnippet())
                    .location(ResourceLocation.fromNamespaceAndPath("soundstage", "pipeline/retained_solid"))
                    .samplers("Sampler1")
                    .build();

    static {
        IrisCompat.drawLike(RenderPipelines.ENTITY_TRANSLUCENT, GLASS_PIPELINE);
        IrisCompat.drawLike(RenderPipelines.ENTITY_TRANSLUCENT, ADDITIVE_EYES_PIPELINE);
        //? if >=26.1 {
        /^IrisCompat.drawLike(RenderPipelines.ENTITY_CUTOUT, RETAINED_CUTOUT_PIPELINE);
        ^///?} else {
        IrisCompat.drawLike(RenderPipelines.ENTITY_CUTOUT_NO_CULL, RETAINED_CUTOUT_PIPELINE);
        //?}
        IrisCompat.drawLike(RenderPipelines.ENTITY_SOLID, RETAINED_SOLID_PIPELINE);
    }

    // Asked every frame; only the first ask for a type makes its retained twin.
    private static RenderType retainable(RenderType type, String name, RenderPipeline pipeline,
                                         ResourceLocation texture) {
        if (!RETAINED.containsKey(type)) RETAINED.putIfAbsent(type, retainedType(name, pipeline, texture));
        return type;
    }

    private static RenderType retainedType(String name, RenderPipeline pipeline, ResourceLocation texture) {
        return Pipelines.renderType(name,
                RenderSetup.builder(pipeline)
                        .withTexture("Sampler0", texture)
                        .useLightmap()
                        .useOverlay()
                        .affectsCrumbling()
                        .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                        .createRenderSetup());
    }

    public static boolean blended(RenderType type) {
        RenderPipeline pipeline = type.pipeline();
        return pipeline == ADDITIVE_EYES_PIPELINE || pipeline == GLASS_PIPELINE;
    }

    // The additive glow is drawn full bright, so it reads no lights.
    public static boolean glow(RenderType type) {
        return type.pipeline() == ADDITIVE_EYES_PIPELINE;
    }

    public static boolean skipsShadowPass(RenderType type) {
        return blended(type);
    }

    public static int submitOrder(RenderType type) {
        RenderPipeline pipeline = type.pipeline();
        boolean pack = IrisCompat.isShaderPackInUse();
        if (pipeline == ADDITIVE_EYES_PIPELINE) return pack ? 2 : 1;
        if (pipeline == GLASS_PIPELINE) return pack ? 1 : 2;
        return 0;
    }

    private static final ResourceLocation VIDEO_SHADER =
            ResourceLocation.fromNamespaceAndPath("soundstage", "core/video_face");

    private static Pipelines.Builder videoPipeline(String location, boolean blended) {
        Pipelines.Builder builder = Pipelines.builder(Pipelines.matricesFogSnippet())
                .location(ResourceLocation.fromNamespaceAndPath("soundstage", location))
                .vertexShader(Pipelines.spirv(VIDEO_SHADER))
                .fragmentShader(Pipelines.spirv(VIDEO_SHADER))
                .samplers("Sampler0")
                .quads(DefaultVertexFormat.BLOCK);
        return blended ? builder.blend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA) : builder;
    }

    public static final RenderPipeline VIDEO_PIPELINE =
            videoPipeline("pipeline/video_edges", false).raw(SoundstageRenderTypes::videoDepth).build();

    public static final RenderPipeline OVERLAY_PIPELINE = videoPipeline("pipeline/screen_overlay", true)
            .define("NO_FOG").raw(SoundstageRenderTypes::overlayDepth).build();

    // Pulled toward the camera: the picture shares the bezel's plane, and its edge lies over the bezel.
    private static void videoDepth(RenderPipeline.Builder raw) {
        //? if >=26.2 {
        /^raw.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(
                com.mojang.blaze3d.platform.CompareOp.GREATER_THAN_OR_EQUAL, true, 1f, 10f));
        ^///?} else if >=26.1 {
        /^raw.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(
                com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, true, -1f, -10f));
        ^///?} else {
        raw.withDepthBias(-1f, -10f);
        //?}
    }

    // Tested against the pack's scene depth without writing it, pulled toward the camera past the level's own copy.
    private static void overlayDepth(RenderPipeline.Builder raw) {
        //? if >=26.2 {
        /^raw.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(
                com.mojang.blaze3d.platform.CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 4f));
        ^///?} else if >=26.1 {
        /^raw.withDepthStencilState(new com.mojang.blaze3d.pipeline.DepthStencilState(
                com.mojang.blaze3d.platform.CompareOp.LESS_THAN_OR_EQUAL, false, -1f, -4f));
        ^///?} else {
        raw.withDepthWrite(false).withDepthBias(-1f, -4f);
        //?}
    }

    public static boolean videoEdgesReady() {
        return Pipelines.compiled(VIDEO_PIPELINE);
    }

    private static final java.util.function.Function<ResourceLocation, RenderType> OVERLAY =
            net.minecraft.Util.memoize(texture -> Pipelines.renderType("soundstage_screen_overlay",
                    RenderSetup.builder(OVERLAY_PIPELINE).withTexture("Sampler0", texture).createRenderSetup()));

    public static RenderType screenOverlay(ResourceLocation texture) {
        return OVERLAY.apply(texture);
    }
    *///?}

    //? if <1.21.11 {
    // Filled on the render thread, where every type is first asked for.
    private static final java.util.Set<RenderType> BLENDED =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final Function<ResourceLocation, RenderType> EYES =
            Util.memoize(texture -> blendedType(RenderType.eyes(texture)));

    private static RenderType blendedType(RenderType type) {
        BLENDED.add(type);
        return type;
    }

    public static boolean blended(RenderType type) {
        return BLENDED.contains(type);
    }

    public static boolean skipsShadowPass(RenderType type) {
        return blended(type);
    }
    //?}

    //? if >=1.21.11 {
    /*public static final RenderPipeline VIDEO_MIP_PIPELINE = cardPipeline("video_mip", "InSampler");
    public static final RenderPipeline VIDEO_PICTURE_PIPELINE = cardPipeline("video_picture", "Planes", "Params");
    public static final RenderPipeline CARD_BLOOM_PIPELINE = cardPipeline("card_bloom", "Base", "Params");
    public static final RenderPipeline CARD_COMPOSE_PIPELINE =
            cardPipeline("card_compose", "Base", "Bloom", "Layers", "Params");

    private static RenderPipeline cardPipeline(String fragment, String... samplers) {
        return pipeline(ResourceLocation.fromNamespaceAndPath("soundstage", "pipeline/" + fragment), "soundstage",
                fragment, samplers);
    }

    private static final java.util.Map<String,
            RenderPipeline> SCENE_PIPELINES = new java.util.concurrent.ConcurrentHashMap<>();

    public static RenderPipeline scenePipeline(String shader) {
        return SCENE_PIPELINES.computeIfAbsent(shader, SoundstageRenderTypes::buildScenePipeline);
    }

    private static RenderPipeline buildScenePipeline(String shader) {
        int colon = shader.indexOf(':');
        String namespace = shader.substring(0, colon), path = shader.substring(colon + 1);
        return pipeline(ResourceLocation.fromNamespaceAndPath("soundstage", "pipeline/scene/" + namespace + "/" + path),
                namespace, path, com.nachtraben.soundstage.client.video.GpuCompose.sceneSamplers());
    }

    public static boolean scenePipelineReady(String shader) {
        return Pipelines.compiled(scenePipeline(shader));
    }

    private static RenderPipeline pipeline(ResourceLocation location, String namespace, String fragment,
                                           String... samplers) {
        ResourceLocation vertex = Pipelines.spirv(
                ResourceLocation.fromNamespaceAndPath("soundstage", "core/video_mip"));
        ResourceLocation pixels = Pipelines.spirv(ResourceLocation.fromNamespaceAndPath(namespace, "core/" + fragment));
        Pipelines.Builder builder = Pipelines.builder()
                .location(location)
                .vertexShader(vertex)
                .fragmentShader(pixels)
                .samplers(samplers)
                .triangles()
                .noDepth();
        return builder.build();
    }

    public static boolean cardReady() {
        return Pipelines.compiled(CARD_BLOOM_PIPELINE) && Pipelines.compiled(CARD_COMPOSE_PIPELINE)
                && Pipelines.compiled(VIDEO_PICTURE_PIPELINE);
    }

    public static boolean videoMipReady() {
        return Pipelines.compiled(VIDEO_MIP_PIPELINE);
    }
    *///?}

    private static final Function<ResourceLocation, RenderType> CAPTION =
            Util.memoize(SoundstageRenderTypes::createCaption);

    // The game's text program over a caption page's texture, sampled linearly through the page's own mip levels. It is
    // pulled toward the camera as the picture is, or a far or slanted picture's pull outgrows the caption's lead.
    public static RenderType caption(ResourceLocation texture) {
        return CAPTION.apply(texture);
    }

    private static RenderType createCaption(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*return RenderTypes.textPolygonOffset(texture);
        *///?} else {
        return create("soundstage_caption",
                DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_TEXT_SHADER)
                        .setTextureState(new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(
                                texture, true, true))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setLightmapState(LIGHTMAP)
                        .setLayeringState(POLYGON_OFFSET_LAYERING)
                        .createCompositeState(false));
        //?}
    }

    private static final Function<ResourceLocation, RenderType> VIDEO =
            Util.memoize(SoundstageRenderTypes::createVideo);

    private static final Function<ResourceLocation, RenderType> VIDEO_EDGES =
            Util.memoize(SoundstageRenderTypes::createVideoEdges);

    // The picture's own program fades its outermost pixels into the bezel; under a shader pack the beacon copy glows.
    public static RenderType video(ResourceLocation texture, boolean edges) {
        return (edges ? VIDEO_EDGES : VIDEO).apply(texture);
    }

    private static RenderType createVideo(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*return Pipelines.renderType("soundstage_video", RenderSetup.builder(RenderPipelines.BEACON_BEAM_OPAQUE)
                .withTexture("Sampler0", texture)
                .sortOnUpload()
                .createRenderSetup());
        *///?} else {

        return create("soundstage_video",
                DefaultVertexFormat.BLOCK,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_BEACON_BEAM_SHADER)
                        .setTextureState(new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(
                                texture, true, true))
                        .setTransparencyState(NO_TRANSPARENCY)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false));
        //?}
    }

    private static RenderType createVideoEdges(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*return Pipelines.renderType("soundstage_video_edges", RenderSetup.builder(VIDEO_PIPELINE)
                .withTexture("Sampler0", texture)
                .sortOnUpload()
                .createRenderSetup());
        *///?} else {

        return create("soundstage_video_edges",
                DefaultVertexFormat.BLOCK,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(new net.minecraft.client.renderer.RenderStateShard.ShaderStateShard(
                                SoundstageRenderTypes::videoShader))
                        .setTextureState(new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(
                                texture, true, true))
                        .setTransparencyState(NO_TRANSPARENCY)
                        .setLayeringState(POLYGON_OFFSET_LAYERING)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .createCompositeState(false));
        //?}
    }

    //? if <1.21.11 {
    private static net.minecraft.client.renderer.ShaderInstance videoShader;

    public static void setVideoShader(net.minecraft.client.renderer.ShaderInstance shader) {
        videoShader = shader;
    }

    public static net.minecraft.client.renderer.ShaderInstance videoShader() {
        return videoShader;
    }

    public static boolean videoEdgesReady() {
        return videoShader != null;
    }

    public static ResourceLocation videoShaderId() {
        return ResourceLocation.fromNamespaceAndPath("soundstage", "soundstage_video");
    }
    //?}

    //? if >=1.21.11 {
    /*public static final RenderPipeline SPIDER_PIPELINE =
            spiderPipeline("pipeline/spider", spiderVertexShader());

    private static ResourceLocation spiderVertexShader() {
        //? if >=26.3 {
        /^return ResourceLocation.fromNamespaceAndPath("soundstage", "core/spider_spirv");
        ^///?} else {
        return ResourceLocation.fromNamespaceAndPath("soundstage", "core/spider");
        //?}
    }

    private static RenderPipeline spiderPipeline(String location, ResourceLocation vertexShader) {
        Pipelines.Builder builder = Pipelines.builder(Pipelines.matricesFogLightDirSnippet())
                .location(ResourceLocation.fromNamespaceAndPath("soundstage", location))
                .vertexShader(vertexShader)
                .fragmentShader("core/entity")
                .define("ALPHA_CUTOUT", 0.1F)
                .define("PER_FACE_LIGHTING")
                .define("NO_OVERLAY")
                .cull(false)
                .samplers("Sampler0", "Sampler2")
                .quads(DefaultVertexFormat.NEW_ENTITY);
        return builder.depthTested(true).build();
    }

    public static boolean spiderShaderReady() {
        return Pipelines.compiled(SPIDER_PIPELINE);
    }
    *///?} else {
    private static net.minecraft.client.renderer.ShaderInstance spiderShader;

    public static void setSpiderShader(net.minecraft.client.renderer.ShaderInstance shader) {
        spiderShader = shader;
    }

    public static net.minecraft.client.renderer.ShaderInstance spiderShader() {
        return spiderShader;
    }

    public static boolean spiderShaderReady() {
        return spiderShader != null;
    }

    // The travel a cached suspension is drawn at, which the suspension program reads before 1.21.11.
    public static void setSpiderDisplacement(float displacement) {
        if (spiderShader == null) return;
        var uniform = spiderShader.getUniform("Displacement");
        if (uniform != null) uniform.set(displacement);
    }

    public static ResourceLocation spiderShaderId() {
        //? if <1.21 {
        /*return ResourceLocation.fromNamespaceAndPath("soundstage", "soundstage_spider_1201");
        *///?} else {
        return ResourceLocation.fromNamespaceAndPath("soundstage", "soundstage_spider");
        //?}
    }
    //?}

    private static final Function<ResourceLocation, RenderType> SPIDER =
            Util.memoize(SoundstageRenderTypes::createSpider);

    public static RenderType spider(ResourceLocation texture) {
        return SPIDER.apply(texture);
    }

    public static RenderType undisplaced(RenderType type) {
        RenderType plain = UNDISPLACED.get(type);
        return plain != null ? plain : type;
    }

    private static final Map<RenderType, RenderType> UNDISPLACED =
            new ConcurrentHashMap<>();

    private static RenderType createSpider(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*RenderType type = Pipelines.renderType("soundstage_spider", RenderSetup.builder(SPIDER_PIPELINE)
                .withTexture("Sampler0", texture)
                .useLightmap()
                .affectsCrumbling()
                .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                .createRenderSetup());
        *///?} else {

        RenderType type = create("soundstage_spider",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                1536,
                true,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new net.minecraft.client.renderer.RenderStateShard.ShaderStateShard(
                                SoundstageRenderTypes::spiderShader))
                        .setTextureState(glassTextureState(texture))
                        .setTransparencyState(NO_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .createCompositeState(true));
        //?}
        UNDISPLACED.put(type, cutoutNoCull(texture));
        return type;
    }

    public static RenderType eyes(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*return ADDITIVE_EYES.apply(texture);
        *///?} else {
        return EYES.apply(texture);
        //?}
    }

    public static RenderType cutoutBlock() {
        //? if >=1.21.11 {
        /*return RenderTypes.cutoutMovingBlock();
        *///?} else {
        return RenderType.cutout();
        //?}
    }

    private static final Map<RenderType, RenderType> RETAINED = new ConcurrentHashMap<>();

    // The type a cached draw of a vanilla type uses from 1.21.11: the same look, fogged at its real distance.
    public static RenderType retained(RenderType type) {
        RenderType retained = RETAINED.get(type);
        return retained != null ? retained : type;
    }

    public static RenderType cutoutNoCull(ResourceLocation texture) {
        //? if >=26.1 {
        /*return retainable(RenderTypes.entityCutout(texture), "soundstage_retained_cutout",
                RETAINED_CUTOUT_PIPELINE, texture);
        *///?} else if >=1.21.11 {
        /*return retainable(RenderTypes.entityCutoutNoCull(texture), "soundstage_retained_cutout",
                RETAINED_CUTOUT_PIPELINE, texture);
        *///?} else {
        return RenderType.entityCutoutNoCull(texture);
        //?}
    }

    public static RenderType entitySolid(ResourceLocation texture) {
        //? if >=1.21.11 {
        /*return retainable(RenderTypes.entitySolid(texture), "soundstage_retained_solid",
                RETAINED_SOLID_PIPELINE, texture);
        *///?} else {
        return RenderType.entitySolid(texture);
        //?}
    }

    //? if <26.3 {
    public static RenderType textBackground() {
        //? if >=1.21.11 {
        /*return RenderTypes.textBackground();
        *///?} else {
        return RenderType.textBackground();
        //?}
    }
    //?}
}
