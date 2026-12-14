package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.core.BlendLayer;
import com.nachtraben.soundstage.core.KnobSweep;
import com.nachtraben.soundstage.core.SpeakerGeometry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.nachtraben.soundstage.client.render.CabinetRenderer.at;

final class PartyBoxRenderer {
    private PartyBoxRenderer() {}

    static final CabinetRenderer.Layout SLAB = new CabinetRenderer.Layout(2, 0, 2, 14, 16, 14, 1, 0.75f, 0.6f, 4.6f,
            14);
    private static final float BODY_X0 = 2, BODY_X1 = 14, BODY_Y1 = 14, BODY_Z0 = 4.6f, BODY_Z1 = 14;

    private static final DriverRenderer.Driver TWEETER =
            new DriverRenderer.Driver(DriverRenderer.Kind.HORN_TWEETER, 8, 13.0f, 5.2f, 2.3f);
    private static final DriverRenderer.Driver WOOFER =
            new DriverRenderer.Driver(DriverRenderer.Kind.MID_WOOFER, 8, 6.0f,
                    SpeakerGeometry.PARTY_BOX_WOOFER_WIDTH_PX);
    static final CabinetRenderer.Hole[] HOLES = {TWEETER.hole(), WOOFER.hole()};
    static final DriverRenderer.Driver[] DRIVERS = {TWEETER, WOOFER};
    private static final CabinetRenderer.RearPort[] REAR_PORTS = {
            new CabinetRenderer.RearPort(8.0f, 9.6f, 1.45f, 4.2f)
    };
    private static final CabinetRenderer.InternalBaffle[] INTERNAL_BAFFLES = {
            new CabinetRenderer.InternalBaffle(2.6f, 11.25f, 2.80f, 13.4f, 11.60f, 13.40f)
    };
    private static final CabinetRenderer.WallCutouts WALL_CUTOUTS =
            new CabinetRenderer.WallCutouts(REAR_PORTS, null, null);
    private static final CabinetRenderer.ClearShell CLEAR_SHELL = (pose, c, rgb, alpha, light, overlay) ->
            CabinetRenderer.clearPanes(pose, c, SLAB, WALL_CUTOUTS, rgb, alpha, light, overlay);

    private static final int PIPE_SEGMENTS = 64;
    private static final int PIPE_QUAD_STEPS = 2;
    private static final float PIPE_CENTER_X = 8f, PIPE_CENTER_Y = 6.0f;
    private static final float PIPE_RADIUS = 4.10f;
    private static final float PIPE_THICKNESS = 0.28f;
    private static final float PIPE_UNLIT_VALUE = 0.18f;
    private static final float BLOOM_HALF = 0.45f;
    private static final float BLOOM_GAIN = 0.72f;
    private static final float SPILL_HALF = 0.85f;
    private static final float SPILL_GAIN = 0.24f;
    private static final int GLOW_TAPER_PAIRS = 4;
    private static final float GLOW_FLOOR_Y = 1.0f;
    private static final ResourceLocation PIPE_GLOW_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/pipe_glow.png");
    private static final float PIPE_PERIMETER = (float) (Math.PI * 2.0 * PIPE_RADIUS);

    private static final float DECK_Y = BODY_Y1;
    private static final int PANEL_RGB = 0x1C1D20;
    private static final int KNOB_RGB = 0x2B2D31;
    private static final int KNOB_RIB_RGB = 0x1E2023;
    private static final int POINTER_RGB = 0xE8E0C2;
    private static final int METER_SEGMENTS = 12;

    private record BoxStaticKey(SpeakerFinish finish, boolean grille, int overlay) {}

    private record BoxIdleKey(SpeakerFinish finish, boolean grille, int overlay) {}

    private record BoxQuietKey(SpeakerFinish finish, boolean grille,
                               float volume, int loopMode, boolean shuffle, boolean locked, int overlay) {}

    private static final StaticMesh DECK_MESH = new StaticMesh();
    private static final StaticMesh DECK_GLOW_MESH = new StaticMesh();
    private static final StaticMesh PIPE_MESH = new StaticMesh();
    private static final StaticMesh PIPE_GLOW_MESH = new StaticMesh();

    private record DeckKey(float volume, int meterLit, boolean playing, int loopMode, boolean shuffle,
                           boolean locked, int overlay) {}

    private record DeckGlowKey(int meterLit, boolean playing, int loopMode, boolean shuffle, boolean locked,
                               int overlay) {}

    private record PipeKey(int litPairs, float z, int overlay) {}

    private record PipeGlowKey(int litPairs, float z, int overlay) {}

    static void render(PartyBoxBlockEntity box, boolean grille, float excursion, float level, float peak,
                       PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);

        var finish = box.getFinish();
        float baffleZ = SLAB.baffleZ();
        float volume = box.getVolume() / (float) IAudioReceiver.MAX_VOLUME;
        int loopMode = box.getLoopMode();
        boolean shuffle = box.isShuffle();
        boolean locked = box.isLocked();
        boolean playing = box.isPlaying();
        boolean clear = finish.isTransparent();
        boolean showDrivers = showsDrivers(finish, grille);
        float pipeZ = pipeZ(grille);
        float pipeFill = Math.max(level, peak * 0.82f);
        boolean quiet = excursion == 0.0f && litPairs(pipeFill) == 0
                && meterLit(level) == 0 && !playing;
        if (quiet) {
            BoxQuietKey quietKey = new BoxQuietKey(finish, grille, volume, loopMode, shuffle, locked, overlay);
            StaticMesh.shared().render(quietKey, light, poseStack, sink, quietKey, PartyBoxRenderer::buildQuiet);
            renderDeckGlow(0f, false, loopMode, shuffle, locked, poseStack, sink, overlay);
            CabinetRenderer.renderClearShell(CLEAR_SHELL, finish, poseStack, sink, light, overlay);
            poseStack.popPose();
            return;
        }

        int meterLit = meterLit(level);
        DeckKey deckKey = new DeckKey(volume, meterLit, playing, loopMode, shuffle, locked, overlay);
        DECK_MESH.render(deckKey, light, poseStack, sink, deckKey, PartyBoxRenderer::buildDeck);
        renderDeckGlow(level, playing, loopMode, shuffle, locked, poseStack, sink, overlay);
        if (excursion == 0.0f || !showDrivers) {
            BoxIdleKey idleKey = new BoxIdleKey(finish, grille, overlay);
            StaticMesh.shared().render(idleKey, light, poseStack, sink, idleKey, PartyBoxRenderer::buildIdle);
        } else {
            BoxStaticKey staticKey = new BoxStaticKey(finish, grille, overlay);
            StaticMesh.shared().render(staticKey, light, poseStack, sink, staticKey, PartyBoxRenderer::buildBody);
            WooferRenderer.renderFrontDynamic(WOOFER.wooferStyle(), excursion, WOOFER.size(), WOOFER.x(),
                    WOOFER.y(),
                    baffleZ, clear, poseStack, sink, light, overlay);
        }

        CabinetRenderer.renderClearShell(CLEAR_SHELL, finish, poseStack, sink, light, overlay);

        renderPipe(pipeFill, pipeZ, poseStack, sink, light, overlay);

        poseStack.popPose();
    }

    private static boolean showsDrivers(SpeakerFinish finish, boolean grille) {
        return finish.isTransparent() || !grille;
    }

    private static float pipeZ(boolean grille) {
        return grille ? SLAB.grilleFrontZ() - 0.04f : SLAB.baffleZ() - 0.24f;
    }

    // Each bake is built from its key alone, so a frame that finds the bake makes no builder.
    private static void buildQuiet(PoseStack scratch, GeometrySink sink, BoxQuietKey key, int light) {
        idleBody(scratch, sink, key.finish(), key.grille(), light, key.overlay());
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                renderDeck(pose, consumer, key.volume(), 0, false, key.loopMode(), key.shuffle(), key.locked(),
                        light, key.overlay())));
        emitPipeStrip(0, pipeZ(key.grille()), sink, light, key.overlay());
    }

    private static void buildIdle(PoseStack scratch, GeometrySink sink, BoxIdleKey key, int light) {
        idleBody(scratch, sink, key.finish(), key.grille(), light, key.overlay());
    }

    private static void idleBody(PoseStack scratch, GeometrySink sink, SpeakerFinish finish, boolean grille,
                                 int light, int overlay) {
        renderStatic(finish, grille, scratch, sink, light, overlay);
        if (showsDrivers(finish, grille)) {
            WooferRenderer.renderFrontDynamic(WOOFER.wooferStyle(), 0.0f, WOOFER.size(), WOOFER.x(), WOOFER.y(),
                    SLAB.baffleZ(), finish.isTransparent(), scratch, sink, light, overlay);
        }
    }

    private static void buildBody(PoseStack scratch, GeometrySink sink, BoxStaticKey key, int light) {
        renderStatic(key.finish(), key.grille(), scratch, sink, light, key.overlay());
    }

    private static void buildDeck(PoseStack scratch, GeometrySink sink, DeckKey key, int light) {
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                renderDeck(pose, consumer, key.volume(), key.meterLit(), key.playing(), key.loopMode(),
                        key.shuffle(), key.locked(), light, key.overlay())));
    }

    private static void renderStatic(SpeakerFinish finish, boolean grille,
                                     PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        boolean clear = finish.isTransparent();
        CabinetRenderer.render(SLAB, finish, grille, HOLES, WALL_CUTOUTS, poseStack, sink, light, overlay);
        if (!clear) {
            CabinetRenderer.renderWoodBoxWithRearPorts(finish, BODY_X0, 0, BODY_Z0, BODY_X1, BODY_Y1, BODY_Z1,
                    REAR_PORTS, sink, light, overlay);
        }

        boolean showDrivers = clear || !grille;
        float baffleZ = SLAB.baffleZ();
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) -> {
            if (showDrivers) {
                DriverRenderer.tweeter(TWEETER, baffleZ, clear, pose, consumer, light, overlay);
            }
            CabinetRenderer.renderInternalBaffles(INTERNAL_BAFFLES, SLAB, clear, pose, consumer, light, overlay);
            CabinetRenderer.renderRearHardware(BODY_Z1, REAR_PORTS, 8.0f, 3.6f,
                    CabinetRenderer.PlateKind.ACTIVE_PARTY_AMP, clear, pose, consumer, light, overlay);
            renderHandles(pose, consumer, light, overlay);
        }));
        if (showDrivers) {
            WooferRenderer.renderFrontStatic(WOOFER.wooferStyle(), WOOFER.size(), WOOFER.x(), WOOFER.y(), baffleZ,
                    clear, poseStack, sink, light, overlay);
        }
    }

    private static void deckKey(PoseStack.Pose pose, VertexConsumer c, float cx, float cz, boolean latched,
                                float top, int light, int overlay) {
        float hx = 0.85f, hz = 0.6f;
        float rise = latched ? 0.10f : 0.22f;
        Mesh.emitBoxUnits(pose, c, cx - hx - 0.14f, top, cz - hz - 0.14f, cx + hx + 0.14f, top + 0.02f, cz + hz + 0.14f,
                0x151618, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - hx, top, cz - hz, cx + hx, top + rise, cz + hz,
                latched ? 0x5E6368 : 0x8C9197, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - hx + 0.16f, top + rise, cz - hz + 0.12f, cx + hx - 0.16f, top + rise + 0.02f,
                cz + hz - 0.12f, latched ? 0x9A9FA4 : 0xD6DADE, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - 0.36f, top + rise + 0.02f, cz + hz - 0.34f, cx + 0.36f, top + rise + 0.04f,
                cz + hz - 0.14f, latched ? 0x6CFF7A : 0x24402A,
                latched ? RenderLight.FULL_BRIGHT : light, overlay);
    }

    private static int meterLit(float level) {
        return Math.round(Mth.clamp(level, 0f, 1f) * METER_SEGMENTS);
    }

    private static int litPairs(float fill) {
        return Math.round(Mth.clamp(fill, 0f, 1f) * (PIPE_SEGMENTS / 2));
    }

    private static void renderPipe(float fill, float z, PoseStack poseStack, GeometrySink sink,
                                   int light, int overlay) {
        renderPipeStrip(fill, z, poseStack, sink, light, overlay);
        renderPipeGlow(fill, z, poseStack, sink, overlay);
    }

    private static void renderPipeStrip(float fill, float z, PoseStack poseStack, GeometrySink sink,
                                        int light, int overlay) {
        PipeKey key = new PipeKey(litPairs(fill), z, overlay);
        PIPE_MESH.render(key, light, poseStack, sink, key, PartyBoxRenderer::buildPipe);
    }

    private static void buildPipe(PoseStack scratch, GeometrySink sink, PipeKey key, int light) {
        emitPipeStrip(key.litPairs(), key.z(), sink, light, key.overlay());
    }

    private static void emitPipeStrip(int litPairs, float z, GeometrySink sink, int light, int overlay) {
        float span = PIPE_PERIMETER / PIPE_SEGMENTS;
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) -> {
            for (int segment = 0; segment < PIPE_SEGMENTS; segment++) {
                boolean on = pairIndex(segment) < litPairs;
                pipeQuad(consumer, pose, segment * span, (segment + 1) * span, PIPE_THICKNESS / 2f,
                        CabinetRenderer.at(z), pipeColor(pairIndex(segment), on ? 1f : PIPE_UNLIT_VALUE), 255,
                        on ? RenderLight.FULL_BRIGHT : light, overlay);
            }
        }));
    }

    private static void renderPipeGlow(float fill, float z, PoseStack poseStack, GeometrySink sink, int overlay) {
        int litPairs = litPairs(fill);
        if (litPairs == 0) return;
        PipeGlowKey key = new PipeGlowKey(litPairs, z, overlay);
        PIPE_GLOW_MESH.renderBlended(BlendLayer.OVER, key, RenderLight.FULL_BRIGHT, poseStack, sink, key,
                PartyBoxRenderer::buildPipeGlow);
    }

    private static void buildPipeGlow(PoseStack scratch, GeometrySink sink, PipeGlowKey key, int light) {
        emitPipeGlow(key.litPairs(), key.z(), sink, key.overlay());
    }

    private static void emitPipeGlow(int litPairs, float z, GeometrySink sink, int overlay) {
        float span = PIPE_PERIMETER / PIPE_SEGMENTS;
        sink.emit(SoundstageRenderTypes.eyes(PIPE_GLOW_TEXTURE), (pose, consumer) -> {
            for (int segment = 0; segment < PIPE_SEGMENTS; segment++) {
                if (pairIndex(segment) < litPairs) {
                    int rgb = pipeColor(pairIndex(segment), 1f);
                    float taper = Mth.clamp((litPairs - pairIndex(segment)) / (float) GLOW_TAPER_PAIRS, 0f, 1f);
                    glowQuad(consumer, pose, segment * span, (segment + 1) * span, SPILL_HALF,
                            CabinetRenderer.at(z - 0.05f), scaled(rgb, SPILL_GAIN * taper), overlay);
                    glowQuad(consumer, pose, segment * span, (segment + 1) * span, BLOOM_HALF,
                            CabinetRenderer.at(z - 0.06f), scaled(rgb, BLOOM_GAIN * taper), overlay);
                }
            }
        });
    }

    private static void glowQuad(VertexConsumer c, PoseStack.Pose pose, float from, float to, float half,
                                 float z, int rgb, int overlay) {
        for (int step = 0; step < PIPE_QUAD_STEPS; step++) {
            float t0 = (float) step / PIPE_QUAD_STEPS, t1 = (float) (step + 1) / PIPE_QUAD_STEPS;
            float[] a = pipePoint(Mth.lerp(t0, from, to));
            float[] b = pipePoint(Mth.lerp(t1, from, to));
            float outA = outerHalf(a, half), outB = outerHalf(b, half);
            vertex(c, pose, a[0] - a[2] * half, a[1] - a[3] * half, z, rgb, 255, 0, 1 - t0,
                    RenderLight.FULL_BRIGHT, overlay);
            vertex(c, pose, b[0] - b[2] * half, b[1] - b[3] * half, z, rgb, 255, 0, 1 - t1,
                    RenderLight.FULL_BRIGHT, overlay);
            vertex(c, pose, b[0] + b[2] * outB, b[1] + b[3] * outB, z, rgb, 255, 1, 1 - t1,
                    RenderLight.FULL_BRIGHT, overlay);
            vertex(c, pose, a[0] + a[2] * outA, a[1] + a[3] * outA, z, rgb, 255, 1, 1 - t0,
                    RenderLight.FULL_BRIGHT, overlay);
        }
    }

    private static float outerHalf(float[] point, float half) {
        if (point[3] >= 0f) return half;
        return Math.max(0f, Math.min(half, (point[1] - GLOW_FLOOR_Y) / -point[3]));
    }

    private static int scaled(int rgb, float gain) {
        int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * gain));
        int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * gain));
        int b = Math.min(255, (int) ((rgb & 0xFF) * gain));
        return (r << 16) | (g << 8) | b;
    }

    private static int pairIndex(int segment) {
        return Math.min(segment, PIPE_SEGMENTS - 1 - segment);
    }

    private static int pipeColor(int pair, float value) {
        float toTop = (pair + 0.5f) / (PIPE_SEGMENTS / 2f);
        float hue = (190.0f * (1.0f - toTop)) / 360.0f;
        float saturation = 1.0f - 0.55f * Mth.clamp((toTop - 0.85f) / 0.15f, 0.0f, 1.0f);
        return Mth.hsvToRgb(hue, saturation, value);
    }

    private static void pipeQuad(VertexConsumer c, PoseStack.Pose pose, float from, float to, float half,
                                 float z, int rgb, int alpha, int light, int overlay) {
        for (int step = 0; step < PIPE_QUAD_STEPS; step++) {
            float t0 = (float) step / PIPE_QUAD_STEPS, t1 = (float) (step + 1) / PIPE_QUAD_STEPS;
            float[] a = pipePoint(Mth.lerp(t0, from, to));
            float[] b = pipePoint(Mth.lerp(t1, from, to));
            vertex(c, pose, a[0] - a[2] * half, a[1] - a[3] * half, z, rgb, alpha, 0, 1 - t0, light, overlay);
            vertex(c, pose, b[0] - b[2] * half, b[1] - b[3] * half, z, rgb, alpha, 0, 1 - t1, light, overlay);
            vertex(c, pose, b[0] + b[2] * half, b[1] + b[3] * half, z, rgb, alpha, 1, 1 - t1, light, overlay);
            vertex(c, pose, a[0] + a[2] * half, a[1] + a[3] * half, z, rgb, alpha, 1, 1 - t0, light, overlay);
        }
    }

    private static float[] pipePoint(float distance) {
        float frac = (distance % PIPE_PERIMETER) / PIPE_PERIMETER;
        if (frac < 0f) frac += 1f;
        float angle = -Mth.HALF_PI + frac * Mth.TWO_PI;
        float nx = Mth.cos(angle), ny = Mth.sin(angle);
        return new float[]{PIPE_CENTER_X + nx * PIPE_RADIUS, PIPE_CENTER_Y + ny * PIPE_RADIUS, nx, ny};
    }

    private static void vertex(VertexConsumer c, PoseStack.Pose pose, float x, float y, float z, int rgb,
                               int alpha, float u, float v, int light, int overlay) {
        c.addVertex(pose.pose(), CabinetRenderer.at(x), CabinetRenderer.at(y), z)
                .setColor((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, alpha)
                .setUv(u, v).setOverlay(overlay).setLight(light);
        Mesh.applyNormal(c, pose, 0, 0, -1);
    }

    private static void renderDeckGlow(float level, boolean playing, int loopMode, boolean shuffle,
                                       boolean locked, PoseStack poseStack, GeometrySink sink, int overlay) {
        int lit = meterLit(level);
        boolean loopLit = loopMode != 0;
        if (!loopLit && !shuffle && lit == 0 && !playing && !locked) return;
        DeckGlowKey key = new DeckGlowKey(lit, playing, loopMode, shuffle, locked, overlay);
        DECK_GLOW_MESH.renderBlended(BlendLayer.UNDER, key, RenderLight.FULL_BRIGHT, poseStack, sink, key,
                PartyBoxRenderer::buildDeckGlow);
    }

    private static void buildDeckGlow(PoseStack scratch, GeometrySink glowSink, DeckGlowKey key, int light) {
        int lit = key.meterLit();
        boolean playing = key.playing();
        boolean loopLit = key.loopMode() != 0;
        boolean shuffle = key.shuffle();
        boolean locked = key.locked();
        int overlay = key.overlay();
        if (loopLit || shuffle) {
            float keyY = CabinetRenderer.at(DECK_Y + 0.25f + 0.20f);
            glowSink.emit(SoundstageRenderTypes.eyes(LAMP_GLOW_TEXTURE), (pose, c) -> {
                if (loopLit) {
                    flatGlow(pose, c, 3.8f, 6.9f, 5.0f, 8.1f, keyY, scaled(0x6CFF7A, DECK_GLOW_GAIN), overlay);
                }
                if (shuffle) {
                    flatGlow(pose, c, 11.0f, 6.9f, 12.2f, 8.1f, keyY, scaled(0x6CFF7A, DECK_GLOW_GAIN), overlay);
                }
            });
        }
        float y = CabinetRenderer.at(DECK_Y + 0.25f + 0.13f);
        if (locked) {
            glowSink.emit(SoundstageRenderTypes.eyes(LAMP_GLOW_TEXTURE), (pose, c) ->
                    flatGlow(pose, c, 2.7f, 11.6f, 4.1f, 13.4f, y, scaled(LOCK_RGB, DECK_GLOW_GAIN), overlay));
        }
        if (lit == 0 && !playing) return;
        if (lit > 0) {
            glowSink.emit(SoundstageRenderTypes.eyes(PIPE_GLOW_TEXTURE), (pose, c) -> {
                float barX0 = 3.6f, barX1 = 12.4f, pitch = (barX1 - barX0) / METER_SEGMENTS;
                for (int i = 0; i < lit; i++) {
                    float t = (i + 0.5f) / METER_SEGMENTS;
                    int rgb = t < 0.6f ? 0x3CE06A : t < 0.85f ? 0xF2B233 : 0xF0453A;
                    flatGlow(pose, c, barX0 + i * pitch, 9.7f, barX0 + (i + 1) * pitch, 11.8f, y,
                            scaled(rgb, DECK_GLOW_GAIN), overlay);
                }
            });
        }
        if (playing) {
            glowSink.emit(SoundstageRenderTypes.eyes(LAMP_GLOW_TEXTURE), (pose, c) ->
                    flatGlow(pose, c, 11.9f, 11.6f, 13.3f, 13.4f, y, scaled(0x55F07A, DECK_GLOW_GAIN), overlay));
        }
    }

    private static final float DECK_GLOW_GAIN = 0.65f;
    private static final int LOCK_RGB = 0xF2B233;
    private static final ResourceLocation LAMP_GLOW_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/tube_halo.png");

    private static void flatGlow(PoseStack.Pose pose, VertexConsumer c, float x0, float z0, float x1, float z1,
                                 float y, int rgb, int overlay) {
        float ax0 = CabinetRenderer.at(x0), ax1 = CabinetRenderer.at(x1);
        float az0 = CabinetRenderer.at(z0), az1 = CabinetRenderer.at(z1);
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        c.addVertex(pose.pose(), ax0, y, az0).setColor(r, g, b, 255).setUv(0, 0).setOverlay(overlay)
                .setLight(RenderLight.FULL_BRIGHT);
                Mesh.applyNormal(c, pose, 0, 1, 0);
        c.addVertex(pose.pose(), ax0, y, az1).setColor(r, g, b, 255).setUv(1, 0).setOverlay(overlay)
                .setLight(RenderLight.FULL_BRIGHT);
                Mesh.applyNormal(c, pose, 0, 1, 0);
        c.addVertex(pose.pose(), ax1, y, az1).setColor(r, g, b, 255).setUv(1, 1).setOverlay(overlay)
                .setLight(RenderLight.FULL_BRIGHT);
                Mesh.applyNormal(c, pose, 0, 1, 0);
        c.addVertex(pose.pose(), ax1, y, az0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(overlay)
                .setLight(RenderLight.FULL_BRIGHT);
                Mesh.applyNormal(c, pose, 0, 1, 0);
    }

    private static void renderDeck(PoseStack.Pose pose, VertexConsumer c, float volume, int lit,
                                   boolean playing, int loopMode, boolean shuffle, boolean locked,
                                   int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, 2.6f, DECK_Y, 5.1f, 13.4f, DECK_Y + 0.25f, 13.5f, PANEL_RGB, light, overlay);
        float top = DECK_Y + 0.25f;

        knob(pose, c, 8f, 7.4f, 1.25f, top, 0.85f, volume, light, overlay);
        deckKey(pose, c, 4.4f, 7.4f, loopMode != 0, top, light, overlay);
        deckKey(pose, c, 11.6f, 7.4f, shuffle, top, light, overlay);

        float barX0 = 3.6f, barX1 = 12.4f, pitch = (barX1 - barX0) / METER_SEGMENTS;
        Mesh.emitBoxUnits(pose, c, barX0 - 0.22f, top, 10.1f, barX1 + 0.22f, top + 0.04f, 11.4f,
                0x111214, light, overlay);
        for (int i = 0; i < METER_SEGMENTS; i++) {
            float t = (i + 0.5f) / METER_SEGMENTS;
            int rgb = t < 0.6f ? 0x3CE06A : t < 0.85f ? 0xF2B233 : 0xF0453A;
            boolean on = i < lit;
            Mesh.emitBoxUnits(pose, c, barX0 + i * pitch + 0.08f, top + 0.02f, 10.35f,
                    barX0 + (i + 1) * pitch - 0.08f, top + 0.14f, 11.15f,
                    on ? rgb : dim(rgb), on ? RenderLight.FULL_BRIGHT : light, overlay);
        }

        Mesh.emitBoxUnits(pose, c, 12.3f, top, 12.2f, 12.9f, top + 0.16f, 12.8f,
                playing ? 0x55F07A : 0x1F3A26, playing ? RenderLight.FULL_BRIGHT : light, overlay);

        Mesh.emitBoxUnits(pose, c, 3.1f, top, 12.2f, 3.7f, top + 0.16f, 12.8f,
                locked ? LOCK_RGB : dim(LOCK_RGB), locked ? RenderLight.FULL_BRIGHT : light, overlay);
    }

    private static void knob(PoseStack.Pose pose, VertexConsumer c, float x, float z, float radius, float base,
                             float height, float value, int light, int overlay) {
        int ribs = 20;
        float top = base + height;
        Vector3f n0 = new Vector3f();
        Vector3f n1 = new Vector3f();
        float ayBase = at(base), ayTop = at(top);
        for (int i = 0; i < ribs; i++) {
            float a0 = (float) (Math.PI * 2 * i / ribs), a1 = (float) (Math.PI * 2 * (i + 1) / ribs);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            int rgb = (i & 1) == 0 ? KNOB_RGB : KNOB_RIB_RGB;
            pose.transformNormal(c0, 0f, s0, n0);
            pose.transformNormal(c1, 0f, s1, n1);
            Mesh.addTintedVertex(c, pose, at(x + c0 * radius), ayBase, at(z + s0 * radius), 0, 1, rgb, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(c, pose, at(x + c0 * radius), ayTop, at(z + s0 * radius), 0, 0, rgb, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(c, pose, at(x + c1 * radius), ayTop, at(z + s1 * radius), 1, 0, rgb, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(c, pose, at(x + c1 * radius), ayBase, at(z + s1 * radius), 1, 1, rgb, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.emitQuad(pose, c,
                    at(x), ayTop, at(z),
                    at(x + c0 * radius), ayTop, at(z + s0 * radius),
                    at(x + c1 * radius), ayTop, at(z + s1 * radius),
                    at(x), ayTop, at(z),
                    0x444850, 255, 0, 1, 0, light, overlay);
            Mesh.emitQuad(pose, c,
                    at(x), at(top + 0.004f), at(z),
                    at(x + c0 * radius * 0.80f), at(top + 0.004f), at(z + s0 * radius * 0.80f),
                    at(x + c1 * radius * 0.80f), at(top + 0.004f), at(z + s1 * radius * 0.80f),
                    at(x), at(top + 0.004f), at(z),
                    0x2D3036, 255, 0, 1, 0, light, overlay);
        }
        float[] sweep = KnobSweep.direction(value);
        float dx = -sweep[0], dz = sweep[1];
        float px = -dz * 0.14f, pz = dx * 0.14f;
        float r0 = radius * 0.2f, r1 = radius * 0.9f, y = top + 0.01f;
        Mesh.emitQuad(pose, c,
                at(x + dx * r0 + px), at(y), at(z + dz * r0 + pz),
                at(x + dx * r1 + px), at(y), at(z + dz * r1 + pz),
                at(x + dx * r1 - px), at(y), at(z + dz * r1 - pz),
                at(x + dx * r0 - px), at(y), at(z + dz * r0 - pz),
                POINTER_RGB, 255, 0, 1, 0, light, overlay);
    }

    private static void renderHandles(PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        for (float[] side : new float[][]{{1.45f, 2.0f}, {14.0f, 14.55f}}) {
            Mesh.emitBoxUnits(pose, c, side[0], 11.4f, 7.6f, side[1], 12.8f, 8.2f, 0x151618, light, overlay);
            Mesh.emitBoxUnits(pose, c, side[0], 11.4f, 10.6f, side[1], 12.8f, 11.2f, 0x151618, light, overlay);
            float gripX0 = side[0] < 8 ? side[0] - 0.25f : side[1] - 0.35f;
            Mesh.emitBoxUnits(pose, c, gripX0, 11.6f, 7.6f, gripX0 + 0.6f, 12.6f, 11.2f, 0x202225, light, overlay);
        }
    }

    private static int dim(int rgb) {
        return (((rgb >> 16) & 0xFF) / 6 << 16) | (((rgb >> 8) & 0xFF) / 6 << 8) | ((rgb & 0xFF) / 6);
    }
}
