package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.SoundstageInit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

final class AtlasSprites {
    private AtlasSprites() {}

    static final RenderType CUTOUT = SoundstageRenderTypes.cutoutNoCull(TextureAtlas.LOCATION_BLOCKS);

    // A sprite looked up once per stitch rather than by name at every emit; a reload forgets it.
    static final class Sprite {
        private final ResourceLocation id;
        private TextureAtlasSprite cached;

        Sprite(String path) {
            id = ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, path);
        }

        TextureAtlasSprite get() {
            TextureAtlasSprite sprite = cached;
            if (sprite == null) cached = sprite = sprite(id);
            return sprite;
        }

        // The body's 0..1 texture coordinates spread over the whole sprite.
        GeometrySink.Emitter mapped(GeometrySink.Emitter body) {
            return (pose, consumer) -> {
                TextureAtlasSprite sprite = get();
                body.accept(pose, new MappedUv(consumer, sprite.getU0(), sprite.getV0(),
                        sprite.getU1() - sprite.getU0(), sprite.getV1() - sprite.getV0()));
            };
        }
    }

    private static final Sprite WHITE = new Sprite("block/white");
    private static final Sprite CONE = new Sprite("block/subwoofer_cone");
    private static final Sprite MID_CONE = new Sprite("block/midwoofer_cone");
    private static final Sprite STUDIO_CONE = new Sprite("block/studio_cone");
    private static final Sprite PERFORATED = new Sprite("block/line_array_grille");
    private static final Sprite[] SPRITES = {WHITE, CONE, MID_CONE, STUDIO_CONE, PERFORATED};

    static TextureAtlasSprite sprite(ResourceLocation id) {
        //? if >=1.21.11 {
        /*return Minecraft.getInstance().getAtlasManager()
                .getAtlasOrThrow(ResourceLocation.withDefaultNamespace("blocks")).getSprite(id);
        *///?} else {
        return Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(id);
        //?}
    }

    static void forget() {
        for (Sprite sprite : SPRITES) sprite.cached = null;
    }

    // Every coordinate pinned to the white sprite's centre, so no filter or mip level reaches a neighbour.
    static GeometrySink.Emitter white(GeometrySink.Emitter body) {
        return (pose, consumer) -> {
            TextureAtlasSprite white = WHITE.get();
            body.accept(pose, new MappedUv(consumer,
                    (white.getU0() + white.getU1()) / 2f, (white.getV0() + white.getV1()) / 2f, 0f, 0f));
        };
    }

    static GeometrySink.Emitter cone(GeometrySink.Emitter body) {
        return CONE.mapped(body);
    }

    static GeometrySink.Emitter midCone(GeometrySink.Emitter body) {
        return MID_CONE.mapped(body);
    }

    static GeometrySink.Emitter studioCone(GeometrySink.Emitter body) {
        return STUDIO_CONE.mapped(body);
    }

    static GeometrySink.Emitter perforated(GeometrySink.Emitter body) {
        return PERFORATED.mapped(body);
    }

    private static final class MappedUv extends ForwardingVertexConsumer {
        private final float u0;
        private final float v0;
        private final float du;
        private final float dv;

        MappedUv(VertexConsumer delegate, float u0, float v0, float du, float dv) {
            super(delegate);
            this.u0 = u0;
            this.v0 = v0;
            this.du = du;
            this.dv = dv;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return super.setUv(u0 + u * du, v0 + v * dv);
        }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v,
                              int overlay, int light, float normalX, float normalY, float normalZ) {
            delegate.addVertex(x, y, z, color, u0 + u * du, v0 + v * dv, overlay, light, normalX, normalY, normalZ);
        }
    }
}
