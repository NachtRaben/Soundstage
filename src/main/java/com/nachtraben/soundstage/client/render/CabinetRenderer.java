package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.BlendLayer;
import com.nachtraben.soundstage.core.WooferKinematics;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;

import java.util.List;
import java.util.TreeSet;

final class CabinetRenderer {
    private CabinetRenderer() {}

    static final ResourceLocation FLAT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/led.png");

    record Layout(float x0, float y0, float z0, float x1, float y1, float z1,
                  float frame, float recess, float grilleDepth, float stepZ, float stepY1) {
        Layout(float x0, float y0, float z0, float x1, float y1, float z1,
               float frame, float recess, float grilleDepth) {
            this(x0, y0, z0, x1, y1, z1, frame, recess, grilleDepth, z1, y1);
        }

        boolean stepped() { return stepZ < z1 && stepY1 < y1; }

        float baffleZ() { return z0 + recess; }

        float grilleFrontZ() { return z0 - grilleDepth; }
    }

    enum HoleShape { CIRCLE, ROUNDED_SQUARE, RECT }

    record Hole(float x, float y, float boundX, float boundY, float innerX, float innerY, HoleShape shape) {
        static Hole circle(float x, float y, float bound, float inner) {
            return new Hole(x, y, bound, bound, inner, inner, HoleShape.CIRCLE);
        }

        static Hole roundedSquare(float x, float y, float bound, float inner) {
            return new Hole(x, y, bound, bound, inner, inner, HoleShape.ROUNDED_SQUARE);
        }

        static Hole rect(float x, float y, float halfW, float halfH) {
            return new Hole(x, y, halfW, halfH, halfW, halfH, HoleShape.RECT);
        }
    }

    record RearPort(float x, float y, float radius, float tubeDepth) {}

    record SideCutout(boolean rightSide, float cy, float cz, float radius) {}

    record SideRectCutout(float cy, float cz, float halfH, float halfZ) {}

    record WallCutouts(RearPort[] rearPorts, SideCutout sideCutout, SideRectCutout[] sideHandles,
                       Hole rearDriverHole) {
        WallCutouts(RearPort[] rearPorts, SideCutout sideCutout, SideRectCutout[] sideHandles) {
            this(rearPorts, sideCutout, sideHandles, null);
        }

        static final WallCutouts NONE = new WallCutouts(null, null, null, null);
    }

    record InternalBaffle(float x0, float y0, float z0, float x1, float y1, float z1, boolean visibleOpaque) {
        InternalBaffle(float x0, float y0, float z0, float x1, float y1, float z1) {
            this(x0, y0, z0, x1, y1, z1, false);
        }

        InternalBaffle mirrored() {
            return new InternalBaffle(16f - x1, y0, z0, 16f - x0, y1, z1, visibleOpaque);
        }
    }

    enum PlateKind {
        PASSIVE_BINDING_POSTS,
        PASSIVE_MINI_POSTS,
        PASSIVE_TERMINAL_POSTS,
        PASSIVE_CONNECTOR_DISH,
        ACTIVE_SUB_PLATE_AMP,
        ACTIVE_STUDIO_AMP,
        ACTIVE_PARTY_AMP,
        SOUNDBAR_INPUT,
        PA_HORN_TAP_POD,
        ACTIVE_PORTABLE_PORTS
    }

    private static final int BAFFLE_RGB = 0x1D1E20;
    private static final float OUTER_BEVEL = 0.30f;
    private static final float OPENING_BEVEL = 0.25f;
    private static final float GRILLE_INSET = 0.55f;
    private static final float GRILLE_BEVEL = 0.15f;
    private static final int HOLE_SEGMENTS = 32;

    static void render(Layout layout, SpeakerFinish finish, boolean grilleOn, Hole[] holes,
                       WallCutouts cutouts, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        TextureAtlasSprite wood = sideSprite(finish.casingBlock());
        TextureAtlasSprite wool = sideSprite(finish.grilleBlock());
        boolean clear = finish.isTransparent();
        WallCutouts c = cutouts == null ? WallCutouts.NONE : cutouts;

        if (!clear || grilleOn) {
            sink.emit(AtlasSprites.CUTOUT, (pose, consumer) -> {
                if (!clear) {
                    casing(pose, consumer, layout, wood, c, light, overlay);
                }
                if (grilleOn) {
                    bevelledPanel(pose, consumer, wool,
                            layout.x0() + GRILLE_INSET, layout.y0() + GRILLE_INSET, layout.grilleFrontZ(),
                            layout.x1() - GRILLE_INSET, layout.y1() - GRILLE_INSET, layout.z0(), GRILLE_BEVEL,
                            light, overlay);
                }
            });
        }

        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) -> {
            baffle(pose, consumer, layout, holes, clear, light, overlay);
            if (clear) {
                clearFrame(pose, consumer, layout, light, overlay);
            }
        }));
    }

    // A see-through casing never samples its sprite (glass is a binary texture): edges here, panes on the glass pass.
    static void clearBoxEdges(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float z0, float x1,
                              float y1, float z1, float e, int light, int overlay) {
        for (int iy = 0; iy < 2; iy++) {
            float ya = iy == 0 ? y0 : y1 - e, yb = iy == 0 ? y0 + e : y1;
            for (int iz = 0; iz < 2; iz++) {
                float za = iz == 0 ? z0 : z1 - e, zb = iz == 0 ? z0 + e : z1;
                edgeBar(pose, c, x0, ya, za, x1, yb, zb, light, overlay);
            }
        }
        for (int ix = 0; ix < 2; ix++) {
            float xa = ix == 0 ? x0 : x1 - e, xb = ix == 0 ? x0 + e : x1;
            for (int iz = 0; iz < 2; iz++) {
                float za = iz == 0 ? z0 : z1 - e, zb = iz == 0 ? z0 + e : z1;
                edgeBar(pose, c, xa, y0 + e, za, xb, y1 - e, zb, light, overlay);
            }
            for (int iy = 0; iy < 2; iy++) {
                float ya = iy == 0 ? y0 : y1 - e, yb = iy == 0 ? y0 + e : y1;
                edgeBar(pose, c, xa, ya, z0 + e, xb, yb, z1 - e, light, overlay);
            }
        }
    }

    // A see-through shell's panes in its own frame. A shell is a constant or kept per design, so it keys its bake.
    interface ClearShell {
        void panes(PoseStack.Pose pose, VertexConsumer c, int rgb, int alpha, int light, int overlay);
    }

    // A shell standing on something opaque has no floor pane: glass draws both sides, so it would fight that top.
    record BoxShell(float x0, float y0, float z0, float x1, float y1, float z1, float e, boolean back, boolean floor)
            implements ClearShell {
        BoxShell(float x0, float y0, float z0, float x1, float y1, float z1, float e, boolean back) {
            this(x0, y0, z0, x1, y1, z1, e, back, true);
        }

        @Override
        public void panes(PoseStack.Pose pose, VertexConsumer c, int rgb, int alpha, int light, int overlay) {
            float ix0 = x0 + e, ix1 = x1 - e, iy0 = y0 + e, iy1 = y1 - e, iz0 = z0 + e, iz1 = z1 - e;
            pane(pose, c, x0, iy0, iz0, x0, iy1, iz1, -1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, x1, iy0, iz0, x1, iy1, iz1, 1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, ix0, y1, iz0, ix1, y1, iz1, 0, 1, 0, rgb, alpha, light, overlay);
            if (floor) pane(pose, c, ix0, y0, iz0, ix1, y0, iz1, 0, -1, 0, rgb, alpha, light, overlay);
            pane(pose, c, ix0, iy0, z0, ix1, iy1, z0, 0, 0, -1, rgb, alpha, light, overlay);
            if (back) pane(pose, c, ix0, iy0, z1, ix1, iy1, z1, 0, 0, 1, rgb, alpha, light, overlay);
        }
    }

    // Every see-through shell is baked once per shell, casing and overlay, and drawn with the blended passes.
    static void renderClearShell(ClearShell shell, SpeakerFinish finish, PoseStack poseStack, GeometrySink sink,
                                 int light, int overlay) {
        if (shell == null || !finish.isTransparent()) return;
        ClearShellKey key = new ClearShellKey(shell, finish.casingBlock(), overlay);
        StaticMesh.shared().renderBlended(BlendLayer.SHELL, key, light, poseStack, sink, key,
                CabinetRenderer::buildClearShell);
    }

    // The panes read the casing alone, so the grille is left out of the key.
    private record ClearShellKey(ClearShell shell, Block casing, int overlay) {}

    private static void buildClearShell(PoseStack scratch, GeometrySink sink, ClearShellKey key, int light) {
        int rgb = paneRgb(key.casing());
        int alpha = paneAlpha(key.casing());
        sink.emit(SoundstageRenderTypes.glass(FLAT_TEXTURE), (pose, c) ->
                key.shell().panes(pose, c, rgb, alpha, light, key.overlay()));
    }

    private static int paneRgb(Block casing) {
        int col = casing.defaultMapColor().col;
        return col == 0 ? CLEAR_PANE_RGB : col;
    }

    private static int paneAlpha(Block casing) {
        return casing.defaultMapColor().col == 0 ? CLEAR_PANE_ALPHA : TINTED_PANE_ALPHA;
    }

    private static final float CLEAR_EDGE = 0.6f;
    private static final int CLEAR_EDGE_RGB = 0x2A2D32;

    private static float clearEdgeFor(Layout l) {
        return Math.min(CLEAR_EDGE, Math.min(l.x1() - l.x0(), l.y1() - l.y0()) * 0.14f);
    }

    private static void clearFrame(PoseStack.Pose pose, VertexConsumer c, Layout l, int light, int overlay) {
        float e = clearEdgeFor(l);
        float x0 = l.x0(), y0 = l.y0(), z0 = l.z0(), x1 = l.x1(), y1 = l.y1(), z1 = l.z1();
        if (l.stepped()) {
            float sz = l.stepZ(), sy = l.stepY1();
            edgeBar(pose, c, x0, y0, z0, x1, y0 + e, z0 + e, light, overlay);
            edgeBar(pose, c, x0, y0, z1 - e, x1, y0 + e, z1, light, overlay);
            edgeBar(pose, c, x0, y1 - e, z0, x1, y1, z0 + e, light, overlay);
            edgeBar(pose, c, x0, y1 - e, sz - e, x1, y1, sz, light, overlay);
            edgeBar(pose, c, x0, sy - e, sz - e, x1, sy, sz, light, overlay);
            edgeBar(pose, c, x0, sy - e, z1 - e, x1, sy, z1, light, overlay);
            for (int ix = 0; ix < 2; ix++) {
                float xa = ix == 0 ? x0 : x1 - e, xb = ix == 0 ? x0 + e : x1;
                edgeBar(pose, c, xa, y0, z0 + e, xb, y0 + e, z1 - e, light, overlay);
                edgeBar(pose, c, xa, y1 - e, z0 + e, xb, y1, sz - e, light, overlay);
                edgeBar(pose, c, xa, sy - e, sz, xb, sy, z1 - e, light, overlay);
                edgeBar(pose, c, xa, y0 + e, z0, xb, y1 - e, z0 + e, light, overlay);
                edgeBar(pose, c, xa, sy, sz - e, xb, y1 - e, sz, light, overlay);
                edgeBar(pose, c, xa, y0 + e, z1 - e, xb, sy - e, z1, light, overlay);
            }
            return;
        }
        clearBoxEdges(pose, c, x0, y0, z0, x1, y1, z1, e, light, overlay);
    }

    private static void edgeBar(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float z0,
                                float x1, float y1, float z1, int light, int overlay) {
        Mesh.emitBox(pose, c, at(x0), at(y0), at(z0), at(x1), at(y1), at(z1), CLEAR_EDGE_RGB, light, overlay);
    }

    private static final int CLEAR_PANE_RGB = 0xB9D2DC;
    private static final int CLEAR_PANE_ALPHA = 58;
    private static final int TINTED_PANE_ALPHA = 118;

    static void clearPanes(PoseStack.Pose pose, VertexConsumer c, Layout l, WallCutouts cutouts,
                                   int rgb, int alpha, int light, int overlay) {
        float e = clearEdgeFor(l);
        float x0 = l.x0(), y0 = l.y0(), z0 = l.z0(), x1 = l.x1(), y1 = l.y1(), z1 = l.z1();
        float ix0 = x0 + e, ix1 = x1 - e, iy0 = y0 + e, iy1 = y1 - e, iz0 = z0 + e, iz1 = z1 - e;
        RearPort[] ports = cutouts == null ? null : cutouts.rearPorts();
        SideCutout sc = cutouts == null ? null : cutouts.sideCutout();
        SideRectCutout[] sh = cutouts == null ? null : cutouts.sideHandles();
        Hole rearHole = cutouts == null ? null : cutouts.rearDriverHole();
        if (l.stepped()) {
            float sz = l.stepZ(), sy = l.stepY1();
            pane(pose, c, x0, iy0, iz0, x0, sy - e, iz1, -1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, x0, sy - e, iz0, x0, iy1, sz - e, -1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, x1, iy0, iz0, x1, sy - e, iz1, 1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, x1, sy - e, iz0, x1, iy1, sz - e, 1, 0, 0, rgb, alpha, light, overlay);
            pane(pose, c, ix0, y1, iz0, ix1, y1, sz - e, 0, 1, 0, rgb, alpha, light, overlay);
            pane(pose, c, ix0, sy, sz, ix1, iy1, sz, 0, 0, 1, rgb, alpha, light, overlay);
            pane(pose, c, ix0, sy, sz, ix1, sy, iz1, 0, 1, 0, rgb, alpha, light, overlay);
            pane(pose, c, ix0, y0, iz0, ix1, y0, iz1, 0, -1, 0, rgb, alpha, light, overlay);
            clearBackPane(pose, c, ix0, iy0, ix1, sy - e, z1, ports, rearHole, rgb, alpha, light, overlay);
            return;
        }
        clearSidePane(pose, c, x0, false, iy0, iy1, iz0, iz1, sc, sh, rgb, alpha, light, overlay);
        clearSidePane(pose, c, x1, true, iy0, iy1, iz0, iz1, sc, sh, rgb, alpha, light, overlay);
        pane(pose, c, ix0, y1, iz0, ix1, y1, iz1, 0, 1, 0, rgb, alpha, light, overlay);
        pane(pose, c, ix0, y0, iz0, ix1, y0, iz1, 0, -1, 0, rgb, alpha, light, overlay);
        clearBackPane(pose, c, ix0, iy0, ix1, iy1, z1, ports, rearHole, rgb, alpha, light, overlay);
    }

    private static void clearBackPane(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float x1, float y1,
                                      float z, RearPort[] ports, Hole rearHole, int rgb, int alpha,
                                      int light, int overlay) {
        boolean hasPorts = ports != null && ports.length > 0;
        if (!hasPorts && rearHole == null) {
            pane(pose, c, x0, y0, z, x1, y1, z, 0, 0, 1, rgb, alpha, light, overlay);
            return;
        }
        TreeSet<Float> xs = new TreeSet<>(List.of(x0, x1));
        TreeSet<Float> ys = new TreeSet<>(List.of(y0, y1));
        if (hasPorts) {
            for (RearPort p : ports) {
                float r = p.radius() * 0.84f;
                xs.add(Mth.clamp(p.x() - r, x0, x1));
                xs.add(Mth.clamp(p.x() + r, x0, x1));
                ys.add(Mth.clamp(p.y() - r, y0, y1));
                ys.add(Mth.clamp(p.y() + r, y0, y1));
            }
        }
        if (rearHole != null) {
            xs.add(Mth.clamp(rearHole.x() - rearHole.boundX(), x0, x1));
            xs.add(Mth.clamp(rearHole.x() + rearHole.boundX(), x0, x1));
            ys.add(Mth.clamp(rearHole.y() - rearHole.boundY(), y0, y1));
            ys.add(Mth.clamp(rearHole.y() + rearHole.boundY(), y0, y1));
        }
        Float[] xa = xs.toArray(new Float[0]);
        Float[] ya = ys.toArray(new Float[0]);
        for (int i = 0; i < xa.length - 1; i++) {
            for (int j = 0; j < ya.length - 1; j++) {
                float mx = (xa[i] + xa[i + 1]) * 0.5f, my = (ya[j] + ya[j + 1]) * 0.5f;
                boolean covered = false;
                if (hasPorts) {
                    for (RearPort p : ports) {
                        float r = p.radius() * 0.84f;
                        covered |= Math.abs(mx - p.x()) < r && Math.abs(my - p.y()) < r;
                    }
                }
                if (rearHole != null) {
                    covered |= Math.abs(mx - rearHole.x()) < rearHole.boundX()
                            && Math.abs(my - rearHole.y()) < rearHole.boundY();
                }
                if (!covered) {
                    pane(pose, c, xa[i], ya[j], z, xa[i + 1], ya[j + 1], z, 0, 0, 1, rgb, alpha, light, overlay);
                }
            }
        }
        float bz = at(z);
        if (hasPorts) {
            for (RearPort p : ports) {
                float r = p.radius() * 0.84f;
                emitClearBackHoleRim(pose, c, Hole.circle(p.x(), p.y(), r, r), bz, rgb, alpha, light, overlay);
            }
        }
        if (rearHole != null) {
            emitClearBackHoleRim(pose, c, rearHole, bz, rgb, alpha, light, overlay);
        }
    }

    private static void emitClearBackHoleRim(PoseStack.Pose pose, VertexConsumer c, Hole h, float bz,
                                             int rgb, int alpha, int light, int overlay) {
        for (int seg = 0; seg < HOLE_SEGMENTS; seg++) {
            float a0 = (float) (Math.PI * 2.0 * seg / HOLE_SEGMENTS);
            float a1 = (float) (Math.PI * 2.0 * (seg + 1) / HOLE_SEGMENTS);
            float[] i0 = holePoint(h, a0), i1 = holePoint(h, a1);
            float[] o0 = squarePoint(h, i0), o1 = squarePoint(h, i1);
            Mesh.emitQuad(pose, c,
                    at(h.x() + i0[0]), at(h.y() + i0[1]), bz,
                    at(h.x() + o0[0]), at(h.y() + o0[1]), bz,
                    at(h.x() + o1[0]), at(h.y() + o1[1]), bz,
                    at(h.x() + i1[0]), at(h.y() + i1[1]), bz,
                    rgb, alpha, 0, 0, 1, light, overlay);
        }
    }

    private static void clearSidePane(PoseStack.Pose pose, VertexConsumer c, float x, boolean rightSide,
                                      float y0, float y1, float z0, float z1,
                                      SideCutout sc, SideRectCutout[] shs, int rgb, int alpha, int light, int overlay) {
        float nx = rightSide ? 1f : -1f;
        if (sc != null && sc.rightSide() == rightSide) {
            float r = sc.radius() * 0.96f;
            float lz = Mth.clamp(sc.cz() - r, z0, z1), rz = Mth.clamp(sc.cz() + r, z0, z1);
            float by = Mth.clamp(sc.cy() - r, y0, y1), ty = Mth.clamp(sc.cy() + r, y0, y1);
            if (by > y0) pane(pose, c, x, y0, z0, x, by, z1, nx, 0, 0, rgb, alpha, light, overlay);
            if (y1 > ty) pane(pose, c, x, ty, z0, x, y1, z1, nx, 0, 0, rgb, alpha, light, overlay);
            if (lz > z0) pane(pose, c, x, by, z0, x, ty, lz, nx, 0, 0, rgb, alpha, light, overlay);
            if (z1 > rz) pane(pose, c, x, by, rz, x, ty, z1, nx, 0, 0, rgb, alpha, light, overlay);
            Hole h = Hole.circle(sc.cz(), sc.cy(), r, r);
            float bx = at(x);
            for (int seg = 0; seg < HOLE_SEGMENTS; seg++) {
                float a0 = (float) (Math.PI * 2.0 * seg / HOLE_SEGMENTS);
                float a1 = (float) (Math.PI * 2.0 * (seg + 1) / HOLE_SEGMENTS);
                float[] i0 = holePoint(h, a0), i1 = holePoint(h, a1);
                float[] o0 = squarePoint(h, i0), o1 = squarePoint(h, i1);
                Mesh.emitQuad(pose, c,
                        bx, at(sc.cy() + i0[1]), at(sc.cz() + i0[0]),
                        bx, at(sc.cy() + o0[1]), at(sc.cz() + o0[0]),
                        bx, at(sc.cy() + o1[1]), at(sc.cz() + o1[0]),
                        bx, at(sc.cy() + i1[1]), at(sc.cz() + i1[0]),
                        rgb, alpha, nx, 0, 0, light, overlay);
            }
            return;
        }
        if (shs != null && shs.length > 0) {
            // The glass stops at the handle's rim, whose inner faces lie in the pane's plane.
            TreeSet<Float> ys = new TreeSet<>(List.of(y0, y1));
            TreeSet<Float> zs = new TreeSet<>(List.of(z0, z1));
            for (SideRectCutout sh : shs) {
                ys.add(Mth.clamp(sh.cy() - sh.halfH(), y0, y1));
                ys.add(Mth.clamp(sh.cy() + sh.halfH(), y0, y1));
                zs.add(Mth.clamp(sh.cz() - sh.halfZ(), z0, z1));
                zs.add(Mth.clamp(sh.cz() + sh.halfZ(), z0, z1));
            }
            Float[] ya = ys.toArray(new Float[0]);
            Float[] za = zs.toArray(new Float[0]);
            for (int i = 0; i < ya.length - 1; i++) {
                for (int j = 0; j < za.length - 1; j++) {
                    float my = (ya[i] + ya[i + 1]) * 0.5f, mz = (za[j] + za[j + 1]) * 0.5f;
                    boolean covered = false;
                    for (SideRectCutout sh : shs) {
                        covered |= Math.abs(my - sh.cy()) < sh.halfH()
                                && Math.abs(mz - sh.cz()) < sh.halfZ();
                    }
                    if (!covered) {
                        pane(pose, c, x, ya[i], za[j], x, ya[i + 1], za[j + 1], nx, 0, 0, rgb, alpha, light, overlay);
                    }
                }
            }
            return;
        }
        pane(pose, c, x, y0, z0, x, y1, z1, nx, 0, 0, rgb, alpha, light, overlay);
    }

    private static void pane(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float z0,
                             float x1, float y1, float z1, float nx, float ny, float nz,
                             int rgb, int alpha, int light, int overlay) {
        // Mesh.emitQuad winds each quad by its normal, so one corner order serves both faces of a plane.
        if (x0 == x1) {
            Mesh.emitQuad(pose, c, at(x0), at(y0), at(z0), at(x0), at(y1), at(z0),
                    at(x0), at(y1), at(z1), at(x0), at(y0), at(z1),
                    rgb, alpha, nx, ny, nz, light, overlay);
        } else if (y0 == y1) {
            Mesh.emitQuad(pose, c, at(x0), at(y0), at(z0), at(x0), at(y0), at(z1),
                    at(x1), at(y0), at(z1), at(x1), at(y0), at(z0),
                    rgb, alpha, nx, ny, nz, light, overlay);
        } else {
            Mesh.emitQuad(pose, c, at(x0), at(y0), at(z0), at(x1), at(y0), at(z0),
                    at(x1), at(y1), at(z0), at(x0), at(y1), at(z0),
                    rgb, alpha, nx, ny, nz, light, overlay);
        }
    }

    // Glass over an opening in a see-through cabinet's front, from its foot up to y1, where a trim covers its edge.
    static void frontWindowPane(PoseStack.Pose pose, VertexConsumer c, Layout l, float y1, int rgb, int alpha,
                                int light, int overlay) {
        pane(pose, c, l.x0(), l.y0(), l.baffleZ(), l.x1(), y1, l.baffleZ(), 0, 0, -1, rgb, alpha, light, overlay);
    }

    private static final int BAFFLE_BACK_RGB = 0x151618;
    static final float BAFFLE_THICKNESS = 0.18f;

    static void baffle(PoseStack.Pose pose, VertexConsumer c, Layout l, Hole[] holes,
                               boolean backFace, int light, int overlay) {
        // Through glass the board runs out to the panes: set behind the frame bars, any margin shows the floor past it.
        float inset = backFace ? 0f : l.frame();
        float bx0 = l.x0() + inset, bx1 = l.x1() - inset;
        float by0 = l.y0() + inset, by1 = l.y1() - inset;
        float bz = at(l.baffleZ());
        float bzBack = bz + (backFace ? BAFFLE_THICKNESS / 16f : 0.003f);
        TreeSet<Float> xs = new TreeSet<>(List.of(bx0, bx1));
        TreeSet<Float> ys = new TreeSet<>(List.of(by0, by1));
        for (Hole h : holes) {
            xs.add(Mth.clamp(h.x() - h.boundX(), bx0, bx1));
            xs.add(Mth.clamp(h.x() + h.boundX(), bx0, bx1));
            ys.add(Mth.clamp(h.y() - h.boundY(), by0, by1));
            ys.add(Mth.clamp(h.y() + h.boundY(), by0, by1));
        }
        Float[] xa = xs.toArray(new Float[0]);
        Float[] ya = ys.toArray(new Float[0]);
        for (int i = 0; i < xa.length - 1; i++) {
            for (int j = 0; j < ya.length - 1; j++) {
                float mx = (xa[i] + xa[i + 1]) / 2f, my = (ya[j] + ya[j + 1]) / 2f;
                boolean covered = false;
                for (Hole h : holes) {
                    covered |= Math.abs(mx - h.x()) < h.boundX() && Math.abs(my - h.y()) < h.boundY();
                }
                if (covered) continue;
                Mesh.emitQuad(pose, c,
                        at(xa[i]), at(ya[j]), bz, at(xa[i]), at(ya[j + 1]), bz,
                        at(xa[i + 1]), at(ya[j + 1]), bz, at(xa[i + 1]), at(ya[j]), bz,
                        BAFFLE_RGB, 255, 0, 0, -1, light, overlay);
                if (backFace) {
                    Mesh.emitQuad(pose, c,
                            at(xa[i + 1]), at(ya[j]), bzBack, at(xa[i + 1]), at(ya[j + 1]), bzBack,
                            at(xa[i]), at(ya[j + 1]), bzBack, at(xa[i]), at(ya[j]), bzBack,
                            BAFFLE_BACK_RGB, 255, 0, 0, 1, light, overlay);
                }
            }
        }
        for (Hole h : holes) {
            if (h.shape() == HoleShape.RECT) continue;
            for (int s = 0; s < HOLE_SEGMENTS; s++) {
                float a0 = (float) (Math.PI * 2.0 * s / HOLE_SEGMENTS);
                float a1 = (float) (Math.PI * 2.0 * (s + 1) / HOLE_SEGMENTS);
                float[] i0 = holePoint(h, a0), i1 = holePoint(h, a1);
                float[] o0 = squarePoint(h, i0), o1 = squarePoint(h, i1);
                // Front and back winding match the outer baffle rects, so shader packs see one surface.
                Mesh.emitQuad(pose, c,
                        at(h.x() + i1[0]), at(h.y() + i1[1]), bz, at(h.x() + o1[0]), at(h.y() + o1[1]), bz,
                        at(h.x() + o0[0]), at(h.y() + o0[1]), bz, at(h.x() + i0[0]), at(h.y() + i0[1]), bz,
                        BAFFLE_RGB, 255, 0, 0, -1, light, overlay);
                if (backFace) {
                    Mesh.emitQuad(pose, c,
                            at(h.x() + i0[0]), at(h.y() + i0[1]), bzBack,
                            at(h.x() + o0[0]), at(h.y() + o0[1]), bzBack,
                            at(h.x() + o1[0]), at(h.y() + o1[1]), bzBack,
                            at(h.x() + i1[0]), at(h.y() + i1[1]), bzBack,
                            BAFFLE_BACK_RGB, 255, 0, 0, 1, light, overlay);
                }
            }
        }
    }

    private static float[] holePoint(Hole h, float angle) {
        if (h.shape() == HoleShape.ROUNDED_SQUARE) {
            Mesh.Point2 p = Mesh.roundedPoint(angle, h.innerX());
            return new float[]{p.x(), p.y()};
        }
        return new float[]{Mth.cos(angle) * h.innerX(), Mth.sin(angle) * h.innerY()};
    }

    private static float[] squarePoint(Hole h, float[] inner) {
        float m = Math.max(Math.abs(inner[0]), Math.abs(inner[1]));
        return new float[]{inner[0] / m * h.boundX(), inner[1] / m * h.boundY()};
    }

    private static final int PORT_TRIM_RGB = 0x26282C;
    private static final int PORT_LIP_RGB = 0x16171A;
    private static final int PORT_TUBE_OUTER_RGB = 0x2B2F36;
    private static final int PORT_TUBE_INNER_RGB = 0x0B0C0E;
    private static final int CUP_PLATE_RGB = 0x181A1D;
    private static final int CUP_RIM_RGB = 0x2A2D32;
    private static final int POST_BRASS_RGB = 0xC9A64B;
    private static final int POST_RED_RGB = 0xB3261E;
    private static final int POST_BLACK_RGB = 0x1D1E21;
    private static final int PCB_GREEN_RGB = 0x1B462C;
    private static final int COIL_COPPER_RGB = 0xC97434;
    private static final int CAP_YELLOW_RGB = 0xC9A238;
    private static final int CONNECTOR_BLUE_RGB = 0x2268B5;
    private static final int HANDLE_RIM_RGB = 0x2B2F36;
    private static final int HANDLE_CUP_RGB = 0x121417;
    private static final int HANDLE_BAR_RGB = 0x424852;
    private static final int PASSIVE_RIM_RGB = 0x25282E;
    private static final int PASSIVE_SURROUND_RGB = 0x17191C;
    private static final int PASSIVE_FACE_RGB = 0x22252A;
    private static final int PASSIVE_BEVEL_RGB = 0x2D3138;
    private static final int MASS_STEEL_RGB = 0x3A4048;
    private static final int BAFFLE_MDF_RGB = 0x26292E;
    private static final int BAFFLE_EDGE_RGB = 0x343940;
    private static final int STEEL_DISH_RGB = 0x3A4048;
    private static final int SCREW_RGB = 0x828B96;
    private static final int CHROME_RGB = 0xAEB6C0;
    private static final int DIAL_BODY_RGB = 0x1E2126;
    private static final int DIAL_CAP_RGB = 0x2B3038;
    private static final int POINTER_WHITE_RGB = 0xEEF2F6;
    private static final int LED_GREEN_RGB = 0x32E864;

    static void renderInternalBaffles(InternalBaffle[] baffles, Layout l, boolean interior,
                                      PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        if (baffles == null || baffles.length == 0) return;
        // A partition meets the front baffle at its back face; started at its front, the two faces would flicker.
        float baffleBack = l.baffleZ() + BAFFLE_THICKNESS;
        for (InternalBaffle b : baffles) {
            if (!interior && !b.visibleOpaque()) continue;
            float z0 = Math.max(b.z0(), baffleBack);
            // The edged back strip continues the board rather than overlapping it, so their sides never share a plane.
            boolean edged = interior && b.z1() - z0 > 0.6f;
            float lip = 0.14f;
            float bodyBack = edged ? b.z1() - lip : b.z1();
            Mesh.emitBoxUnits(pose, c, b.x0(), b.y0(), z0, b.x1(), b.y1(), bodyBack,
                    BAFFLE_MDF_RGB, light, overlay);
            if (edged) {
                Mesh.emitBoxUnits(pose, c, b.x0(), b.y0(), bodyBack, b.x1(), b.y1(), b.z1() + 0.02f,
                        BAFFLE_EDGE_RGB, light, overlay);
            }
        }
    }

    static void renderRearHardware(float backZ, RearPort[] ports, float cupX, float cupY,
                                   PlateKind plateKind, boolean interior,
                                   PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        if (ports != null) {
            for (RearPort port : ports) {
                if (port != null && port.radius() > 0f) {
                    renderRearPortTube(backZ, port, interior, pose, c, light, overlay);
                }
            }
        }
        if (plateKind != null && cupX > 0f) {
            renderTerminalPlate(backZ, cupX, cupY, plateKind, interior, pose, c, light, overlay);
        }
    }

    private static void renderRearPortTube(float backZ, RearPort port, boolean interior,
                                           PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float cx = at(port.x()), cy = at(port.y());
        float outer = port.radius() / 16f;
        float inner = outer * 0.72f;
        float tubeOuter = outer * 0.84f;
        float zWall = at(backZ);
        float zFront = at(backZ + 0.14f);
        float zInner = at(backZ - Math.max(1.5f, port.tubeDepth()));

        Mesh.emitOffsetCylinderShell(pose, c, cx, cy, outer, zWall, zFront, PORT_TRIM_RGB, light, overlay);
        Mesh.emitOffsetAnnulus(pose, c, cx, cy, inner, outer, zFront, PORT_TRIM_RGB, 1f, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, cx, cy, inner, zInner, zFront, -1f, PORT_TUBE_INNER_RGB, light, overlay);
        if (!interior) {
            Mesh.emitOffsetDisc(pose, c, cx, cy, inner, zInner, 0x050607, 1f, light, overlay);
        } else {
            Mesh.emitOffsetCylinderShell(pose, c, cx, cy, tubeOuter, zInner, zWall, PORT_TUBE_OUTER_RGB, light,
                    overlay);
            Mesh.emitOffsetAnnulus(pose, c, cx, cy, inner, tubeOuter, zInner, PORT_LIP_RGB, -1f, light, overlay);
            float bellR = outer * 0.96f;
            float zBell = zInner + 0.35f / 16f;
            Mesh.emitOffsetCylinderShell(pose, c, cx, cy, bellR, zInner, zBell, PORT_TRIM_RGB, light, overlay);
            Mesh.emitOffsetAnnulus(pose, c, cx, cy, tubeOuter, bellR, zBell, PORT_TRIM_RGB, 1f, light, overlay);
            Mesh.emitOffsetAnnulus(pose, c, cx, cy, inner, bellR, zInner, PORT_TRIM_RGB, -1f, light, overlay);
        }
    }

    private static void renderTerminalPlate(float backZ, float cupX, float cupY, PlateKind kind,
                                            boolean interior, PoseStack.Pose pose, VertexConsumer c,
                                            int light, int overlay) {
        switch (kind) {
            case PASSIVE_BINDING_POSTS -> renderPassiveCup(backZ, cupX, cupY, 1.75f, 1.15f, true, interior,
                    pose, c, light, overlay);
            case PASSIVE_MINI_POSTS -> renderPassiveCup(backZ, cupX, cupY, 1.55f, 0.95f, false, interior,
                    pose, c, light, overlay);
            case PASSIVE_TERMINAL_POSTS -> renderTerminalCup(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case PASSIVE_CONNECTOR_DISH -> renderConnectorDish(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case ACTIVE_SUB_PLATE_AMP -> renderSubPlateAmp(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case ACTIVE_STUDIO_AMP -> renderStudioAmpPlate(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case ACTIVE_PARTY_AMP -> renderPartyAmpPlate(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case SOUNDBAR_INPUT -> renderSoundbarInputBay(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case PA_HORN_TAP_POD -> renderPaHornTapPod(backZ, cupX, cupY, interior, pose, c, light, overlay);
            case ACTIVE_PORTABLE_PORTS -> renderPortablePortBay(backZ, cupX, cupY, interior, pose, c, light, overlay);
        }
    }

    private static void renderPassiveCup(float backZ, float cupX, float cupY, float halfW, float halfH,
                                         boolean withCrossover, boolean interior,
                                         PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, cupX - halfW, cupY - halfH, backZ - 0.08f,
                cupX + halfW, cupY + halfH, backZ + 0.11f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.20f, cupY - halfH + 0.20f, backZ - 0.02f,
                cupX + halfW - 0.20f, cupY + halfH - 0.20f, backZ + 0.14f, CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, cupX - halfW, cupY - halfH, cupX + halfW, cupY + halfH, backZ + 0.15f,
                0.22f, light, overlay);
        float dx = halfW * 0.44f;
        rearBindingPost(pose, c, cupX - dx, cupY, backZ + 0.14f, POST_RED_RGB, light, overlay);
        rearBindingPost(pose, c, cupX + dx, cupY, backZ + 0.14f, POST_BLACK_RGB, light, overlay);
        if (!interior) return;
        if (withCrossover) {
            float pcbZ1 = backZ - 0.16f, pcbZ0 = pcbZ1 - 0.20f;
            Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.15f, cupY - halfH + 0.15f, pcbZ0,
                    cupX + halfW - 0.15f, cupY + halfH - 0.15f, pcbZ1, PCB_GREEN_RGB, light, overlay);
            Mesh.emitOffsetCylinderShell(pose, c, at(cupX - 0.65f), at(cupY), 0.52f / 16f,
                    at(pcbZ0 - 0.60f), at(pcbZ0), COIL_COPPER_RGB, light, overlay);
            Mesh.emitOffsetDisc(pose, c, at(cupX - 0.65f), at(cupY), 0.52f / 16f,
                    at(pcbZ0 - 0.60f), COIL_COPPER_RGB, -1f, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX + 0.18f, cupY + 0.14f, pcbZ0 - 0.42f,
                    cupX + 1.25f, cupY + 0.68f, pcbZ0, CAP_YELLOW_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX + 0.18f, cupY - 0.68f, pcbZ0 - 0.36f,
                    cupX + 1.18f, cupY - 0.14f, pcbZ0, 0xD2D6DC, light, overlay);
        } else {
            Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.20f, cupY - halfH + 0.20f, backZ - 0.48f,
                    cupX + halfW - 0.20f, cupY + halfH - 0.20f, backZ - 0.10f, 0x1A1D22, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX - dx - 0.16f, cupY - 0.14f, backZ - 0.55f,
                    cupX - dx + 0.16f, cupY + 0.14f, backZ - 0.46f, POST_BRASS_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX + dx - 0.16f, cupY - 0.14f, backZ - 0.55f,
                    cupX + dx + 0.16f, cupY + 0.14f, backZ - 0.46f, POST_BRASS_RGB, light, overlay);
        }
    }

    private static void renderTerminalCup(float backZ, float cupX, float cupY, boolean interior,
                                        PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 2.05f, halfH = 1.85f;
        Mesh.emitBoxUnits(pose, c, cupX - halfW, cupY - halfH, backZ - 0.08f,
                cupX + halfW, cupY + halfH, backZ + 0.11f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.22f, cupY - halfH + 0.22f, backZ - 0.02f,
                cupX + halfW - 0.22f, cupY + halfH - 0.22f, backZ + 0.14f, CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, cupX - halfW, cupY - halfH, cupX + halfW, cupY + halfH, backZ + 0.15f,
                0.24f, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.94f, cupY - 0.72f, backZ + 0.14f,
                cupX - 0.66f, cupY + 0.72f, backZ + 0.24f, POST_BRASS_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX + 0.66f, cupY - 0.72f, backZ + 0.14f,
                cupX + 0.94f, cupY + 0.72f, backZ + 0.24f, POST_BRASS_RGB, light, overlay);
        rearBindingPost(pose, c, cupX - 0.80f, cupY + 0.72f, backZ + 0.14f, POST_RED_RGB, light, overlay);
        rearBindingPost(pose, c, cupX + 0.80f, cupY + 0.72f, backZ + 0.14f, POST_BLACK_RGB, light, overlay);
        rearBindingPost(pose, c, cupX - 0.80f, cupY - 0.72f, backZ + 0.14f, POST_RED_RGB, light, overlay);
        rearBindingPost(pose, c, cupX + 0.80f, cupY - 0.72f, backZ + 0.14f, POST_BLACK_RGB, light, overlay);
        if (interior) {
            float pcbZ1 = backZ - 0.16f, pcbZ0 = pcbZ1 - 0.22f;
            Mesh.emitBoxUnits(pose, c, cupX - 1.85f, cupY - 1.65f, pcbZ0,
                    cupX + 1.85f, cupY + 1.65f, pcbZ1, PCB_GREEN_RGB, light, overlay);
            for (float cy : new float[]{cupY + 0.68f, cupY - 0.68f}) {
                Mesh.emitOffsetCylinderShell(pose, c, at(cupX - 0.72f), at(cy), 0.56f / 16f,
                        at(pcbZ0 - 0.65f), at(pcbZ0), COIL_COPPER_RGB, light, overlay);
                Mesh.emitOffsetDisc(pose, c, at(cupX - 0.72f), at(cy), 0.56f / 16f,
                        at(pcbZ0 - 0.65f), COIL_COPPER_RGB, -1f, light, overlay);
            }
            Mesh.emitBoxUnits(pose, c, cupX + 0.25f, cupY + 0.35f, pcbZ0 - 0.48f,
                    cupX + 1.45f, cupY + 1.15f, pcbZ0, CAP_YELLOW_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX + 0.25f, cupY - 0.45f, pcbZ0 - 0.44f,
                    cupX + 1.45f, cupY + 0.15f, pcbZ0, CAP_YELLOW_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX + 0.25f, cupY - 1.25f, pcbZ0 - 0.38f,
                    cupX + 1.38f, cupY - 0.68f, pcbZ0, 0xD2D6DC, light, overlay);
        }
    }

    private static void renderConnectorDish(float backZ, float cupX, float cupY, boolean interior,
                                          PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 2.45f, halfH = 1.45f;
        Mesh.emitBoxUnits(pose, c, cupX - halfW, cupY - halfH, backZ - 0.08f,
                cupX + halfW, cupY + halfH, backZ + 0.10f, STEEL_DISH_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.26f, cupY - halfH + 0.26f, backZ - 0.02f,
                cupX + halfW - 0.26f, cupY + halfH - 0.26f, backZ + 0.13f, CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, cupX - halfW, cupY - halfH, cupX + halfW, cupY + halfH, backZ + 0.11f,
                0.22f, light, overlay);
        connectorJack(pose, c, cupX - 1.02f, cupY, backZ + 0.13f, light, overlay);
        connectorJack(pose, c, cupX + 1.02f, cupY, backZ + 0.13f, light, overlay);
        if (interior) {
            Mesh.emitBoxUnits(pose, c, cupX - 2.15f, cupY - 1.15f, backZ - 0.48f,
                    cupX + 2.15f, cupY + 1.15f, backZ - 0.10f, 0x1A1D22, light, overlay);
            for (float jx : new float[]{cupX - 1.02f, cupX + 1.02f}) {
                Mesh.emitOffsetCylinderShell(pose, c, at(jx), at(cupY), 0.46f / 16f,
                        at(backZ - 0.75f), at(backZ - 0.46f), 0x262B32, light, overlay);
                Mesh.emitOffsetDisc(pose, c, at(jx), at(cupY), 0.46f / 16f,
                        at(backZ - 0.75f), 0x1C2026, -1f, light, overlay);
            }
        }
    }

    private static void renderSubPlateAmp(float backZ, float cupX, float cupY, boolean interior,
                                          PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 3.25f, halfH = 4.35f;
        float x0 = cupX - halfW, x1 = cupX + halfW, y0 = cupY - halfH, y1 = cupY + halfH;
        Mesh.emitBoxUnits(pose, c, x0, y0, backZ - 0.10f, x1, y1, backZ + 0.10f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0 + 0.22f, y0 + 0.22f, backZ - 0.02f, x1 - 0.22f, y1 - 0.22f, backZ + 0.14f,
                CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, x0, y0, x1, y1, backZ + 0.11f, 0.22f, light, overlay);
        heatsinkFins(pose, c, x0 + 0.45f, x1 - 0.45f, cupY + 1.25f, y1 - 0.42f, backZ + 0.14f, 9, 0.26f,
                light, overlay);
        knurledDial(pose, c, cupX - 1.95f, cupY + 0.10f, backZ + 0.14f, 0.54f, 0.28f, -40f, light, overlay);
        knurledDial(pose, c, cupX - 0.48f, cupY + 0.10f, backZ + 0.14f, 0.54f, 0.28f, 35f, light, overlay);
        toggleSwitch(pose, c, cupX - 1.22f, cupY - 0.92f, backZ + 0.14f, true, light, overlay);
        rcaJack(pose, c, cupX + 1.05f, cupY + 0.45f, backZ + 0.14f, 0xA84CD8, light, overlay);
        rcaJack(pose, c, cupX + 1.95f, cupY + 0.45f, backZ + 0.14f, POST_RED_RGB, light, overlay);
        rcaJack(pose, c, cupX + 1.95f, cupY - 0.42f, backZ + 0.14f, 0xD8DCE0, light, overlay);
        Mesh.emitOffsetDisc(pose, c, at(cupX + 1.05f), at(cupY - 0.42f), 0.18f / 16f, at(backZ + 0.16f),
                LED_GREEN_RGB, 1f, RenderLight.FULL_BRIGHT, overlay);
        iecInlet(pose, c, cupX - 1.35f, y0 + 1.15f, backZ + 0.14f, light, overlay);
        powerRocker(pose, c, cupX + 1.35f, y0 + 1.15f, backZ + 0.14f, light, overlay);
        if (interior) {
            Mesh.emitBoxUnits(pose, c, x0 + 0.25f, y0 + 0.25f, backZ - 1.25f,
                    x1 - 0.25f, y1 - 0.25f, backZ - 0.12f, 0x1D2025, light, overlay);
            Mesh.emitOffsetCylinderShell(pose, c, at(cupX), at(cupY - 1.2f), 0.80f / 16f,
                    at(backZ - 1.80f), at(backZ - 1.25f), COIL_COPPER_RGB, light, overlay);
            Mesh.emitOffsetDisc(pose, c, at(cupX), at(cupY - 1.2f), 0.80f / 16f,
                    at(backZ - 1.80f), 0x26292E, -1f, light, overlay);
        }
    }

    private static void renderStudioAmpPlate(float backZ, float cupX, float cupY, boolean interior,
                                             PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 3.15f, halfH = 4.25f;
        float x0 = cupX - halfW, x1 = cupX + halfW, y0 = cupY - halfH, y1 = cupY + halfH;
        Mesh.emitBoxUnits(pose, c, x0, y0, backZ - 0.10f, x1, y1, backZ + 0.10f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0 + 0.20f, y0 + 0.20f, backZ - 0.02f, x1 - 0.20f, y1 - 0.20f, backZ + 0.14f,
                CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, x0, y0, x1, y1, backZ + 0.11f, 0.20f, light, overlay);
        heatsinkFins(pose, c, x0 + 0.42f, x1 - 0.42f, cupY + 1.45f, y1 - 0.42f, backZ + 0.14f, 8, 0.24f,
                light, overlay);
        xlrFemaleJack(pose, c, cupX - 1.62f, cupY + 0.15f, backZ + 0.14f, light, overlay);
        trsJack(pose, c, cupX - 0.10f, cupY + 0.15f, backZ + 0.14f, light, overlay);
        knurledDial(pose, c, cupX + 1.65f, cupY + 0.25f, backZ + 0.14f, 0.52f, 0.26f, 0f, light, overlay);
        toggleSwitch(pose, c, cupX + 1.12f, cupY - 0.92f, backZ + 0.14f, true, light, overlay);
        toggleSwitch(pose, c, cupX + 2.12f, cupY - 0.92f, backZ + 0.14f, false, light, overlay);
        iecInlet(pose, c, cupX - 1.35f, y0 + 1.10f, backZ + 0.14f, light, overlay);
        powerRocker(pose, c, cupX + 0.95f, y0 + 1.10f, backZ + 0.14f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, at(cupX + 2.15f), at(y0 + 1.10f), 0.18f / 16f, at(backZ + 0.16f),
                LED_GREEN_RGB, 1f, RenderLight.FULL_BRIGHT, overlay);
        if (interior) {
            Mesh.emitBoxUnits(pose, c, x0 + 0.25f, y0 + 0.25f, backZ - 0.72f,
                    x1 - 0.25f, y1 - 0.25f, backZ - 0.12f, PCB_GREEN_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, x0 + 0.55f, cupY + 1.35f, backZ - 1.10f,
                    x1 - 0.55f, y1 - 0.55f, backZ - 0.72f, 0x262A30, light, overlay);
            for (float cx : new float[]{cupX - 1.10f, cupX + 1.10f}) {
                Mesh.emitOffsetCylinderShell(pose, c, at(cx), at(cupY - 1.15f), 0.44f / 16f,
                        at(backZ - 1.10f), at(backZ - 0.72f), 0x1E2630, light, overlay);
                Mesh.emitOffsetDisc(pose, c, at(cx), at(cupY - 1.15f), 0.44f / 16f,
                        at(backZ - 1.10f), CHROME_RGB, -1f, light, overlay);
            }
        }
    }

    private static void renderPartyAmpPlate(float backZ, float cupX, float cupY, boolean interior,
                                            PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 2.85f, halfH = 2.20f;
        float x0 = cupX - halfW, x1 = cupX + halfW, y0 = cupY - halfH, y1 = cupY + halfH;
        Mesh.emitBoxUnits(pose, c, x0, y0, backZ - 0.10f, x1, y1, backZ + 0.10f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0 + 0.20f, y0 + 0.20f, backZ - 0.02f, x1 - 0.20f, y1 - 0.20f, backZ + 0.14f,
                CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, x0, y0, x1, y1, backZ + 0.11f, 0.20f, light, overlay);
        heatsinkFins(pose, c, x0 + 0.42f, cupX - 0.35f, cupY + 0.30f, y1 - 0.38f, backZ + 0.14f, 5, 0.22f,
                light, overlay);
        iecInlet(pose, c, cupX - 1.48f, cupY - 0.92f, backZ + 0.14f, light, overlay);
        powerRocker(pose, c, cupX + 0.15f, cupY - 0.92f, backZ + 0.14f, light, overlay);
        trsJack(pose, c, cupX + 0.95f, cupY + 0.92f, backZ + 0.14f, light, overlay);
        trsJack(pose, c, cupX + 1.95f, cupY + 0.92f, backZ + 0.14f, light, overlay);
        knurledDial(pose, c, cupX + 1.55f, cupY - 0.65f, backZ + 0.14f, 0.48f, 0.26f, -25f, light, overlay);
        if (interior) {
            Mesh.emitBoxUnits(pose, c, x0 + 0.25f, y0 + 0.25f, backZ - 1.25f,
                    x1 - 0.25f, y1 - 0.25f, backZ - 0.12f, 0x1D2025, light, overlay);
            Mesh.emitOffsetCylinderShell(pose, c, at(cupX), at(cupY), 0.70f / 16f,
                    at(backZ - 1.75f), at(backZ - 1.25f), COIL_COPPER_RGB, light, overlay);
            Mesh.emitOffsetDisc(pose, c, at(cupX), at(cupY), 0.70f / 16f,
                    at(backZ - 1.75f), 0x26292E, -1f, light, overlay);
        }
    }

    private static void renderSoundbarInputBay(float backZ, float cupX, float cupY, boolean interior,
                                               PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 2.55f, halfH = 1.05f;
        Mesh.emitBoxUnits(pose, c, cupX - halfW, cupY - halfH, backZ - 0.08f,
                cupX + halfW, cupY + halfH, backZ + 0.10f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - halfW + 0.18f, cupY - halfH + 0.18f, backZ - 0.02f,
                cupX + halfW - 0.18f, cupY + halfH - 0.18f, backZ + 0.14f, CUP_PLATE_RGB, light, overlay);
        cornerScrews(pose, c, cupX - halfW, cupY - halfH, cupX + halfW, cupY + halfH, backZ + 0.11f,
                0.18f, light, overlay);
        float acX = cupX - 1.45f;
        Mesh.emitBoxUnits(pose, c, acX - 0.54f, cupY - 0.32f, backZ + 0.14f,
                acX + 0.54f, cupY + 0.32f, backZ + 0.23f, 0x0A0B0D, light, overlay);
        Mesh.emitBoxUnits(pose, c, acX - 0.26f, cupY - 0.07f, backZ + 0.18f,
                acX - 0.13f, cupY + 0.07f, backZ + 0.27f, POST_BRASS_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, acX + 0.13f, cupY - 0.07f, backZ + 0.18f,
                acX + 0.26f, cupY + 0.07f, backZ + 0.27f, POST_BRASS_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.46f, cupY - 0.24f, backZ + 0.14f,
                cupX + 0.50f, cupY + 0.24f, backZ + 0.23f, 0x4A5058, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.36f, cupY - 0.14f, backZ + 0.18f,
                cupX + 0.40f, cupY + 0.14f, backZ + 0.25f, 0x08090B, light, overlay);
        float optX = cupX + 1.45f;
        Mesh.emitBoxUnits(pose, c, optX - 0.34f, cupY - 0.34f, backZ + 0.14f,
                optX + 0.34f, cupY + 0.34f, backZ + 0.24f, 0x101215, light, overlay);
        Mesh.emitBoxUnits(pose, c, optX - 0.15f, cupY - 0.15f, backZ + 0.22f,
                optX + 0.15f, cupY + 0.15f, backZ + 0.26f, 0x9E2620, light, overlay);
        if (interior) {
            Mesh.emitBoxUnits(pose, c, cupX - 2.35f, cupY - 0.88f, backZ - 0.85f,
                    cupX + 2.35f, cupY + 0.88f, backZ - 0.12f, PCB_GREEN_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX - 0.85f, cupY - 0.45f, backZ - 0.96f,
                    cupX + 0.85f, cupY + 0.45f, backZ - 0.85f, 0x262A30, light, overlay);
        }
    }

    private static void renderPaHornTapPod(float backZ, float cupX, float cupY, boolean interior,
                                           PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float x = at(cupX), y = at(cupY);
        float collarR = 2.65f / 16f;
        float podR = 2.30f / 16f;
        float zFlange = at(backZ - 0.05f);
        float zCollar = at(backZ + 0.34f);
        float zBarrelEnd = at(backZ + 2.80f);

        Mesh.emitOffsetCylinderShell(pose, c, x, y, collarR, zFlange, zCollar, 0x3D4249, light, overlay);
        Mesh.emitOffsetAnnulus(pose, c, x, y, podR, collarR, zCollar, 0x4E545D, 1f, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, podR, zCollar, zBarrelEnd, 0x5A6068, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, podR, zBarrelEnd, 0x464B53, 1f, light, overlay);

        float bx0 = cupX - 1.65f, bx1 = cupX + 1.65f;
        float by0 = cupY - 1.55f, by1 = cupY + 1.55f;
        float bz0 = backZ + 2.65f, bz1 = backZ + 5.02f;
        Mesh.emitBoxUnits(pose, c, bx0, by0, bz0, bx1, by1, bz1, 0x484E56, light, overlay);
        Mesh.emitBoxUnits(pose, c, bx0 - 0.14f, by0 - 0.14f, bz1 - 0.04f,
                bx1 + 0.14f, by1 + 0.14f, backZ + 5.20f, 0x2B2F36, light, overlay);
        cornerScrews(pose, c, bx0 - 0.14f, by0 - 0.14f, bx1 + 0.14f, by1 + 0.14f,
                backZ + 5.21f, 0.24f, light, overlay);

        knurledDial(pose, c, cupX, cupY + 0.38f, backZ + 5.20f, 0.56f, 0.22f, -35f, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.85f, cupY - 1.05f, backZ + 5.20f,
                cupX + 0.85f, cupY - 0.55f, backZ + 5.26f, 0x8F97A2, light, overlay);

        float glandZ0 = backZ + 3.40f, glandZ1 = backZ + 4.30f;
        Mesh.emitBoxUnits(pose, c, cupX - 0.44f, by0 - 0.42f, glandZ0,
                cupX + 0.44f, by0 + 0.02f, glandZ1, 0x32373E, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.34f, by0 - 0.72f, glandZ0 + 0.10f,
                cupX + 0.34f, by0 - 0.42f, glandZ1 - 0.10f, 0x1D2024, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.24f, by0 - 1.04f, glandZ0 + 0.20f,
                cupX + 0.24f, by0 - 0.72f, glandZ1 - 0.20f, 0x15171A, light, overlay);
        Mesh.emitBoxUnits(pose, c, cupX - 0.14f, by0 - 1.38f, glandZ0 + 0.30f,
                cupX + 0.14f, by0 - 1.04f, glandZ1 - 0.30f, 0x0E1012, light, overlay);

        if (interior) {
            Mesh.emitOffsetCylinderShell(pose, c, x, y, 1.35f / 16f, at(backZ - 0.40f), at(backZ + 1.40f),
                    0x2A2D33, light, overlay);
            Mesh.emitOffsetDisc(pose, c, x, y, 1.35f / 16f, at(backZ - 0.40f), 0x4A5159, -1f, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX - 0.90f, cupY - 0.85f, bz0 + 0.30f,
                    cupX + 0.90f, cupY + 0.85f, bz1 - 0.45f, COIL_COPPER_RGB, light, overlay);
        }
    }

    private static void renderPortablePortBay(float backZ, float cupX, float cupY, boolean interior,
                                             PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float halfW = 2.05f, halfH = 0.82f;
        float x0 = cupX - halfW, x1 = cupX + halfW, y0 = cupY - halfH, y1 = cupY + halfH;
        Mesh.emitBoxUnits(pose, c, x0, y0, backZ - 0.06f, x1, y1, backZ + 0.08f, CUP_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0 + 0.16f, y0 + 0.16f, backZ - 0.02f, x1 - 0.16f, y1 - 0.16f, backZ + 0.11f,
                CUP_PLATE_RGB, light, overlay);

        float usbX = cupX - 0.98f;
        Mesh.emitBoxUnits(pose, c, usbX - 0.48f, cupY - 0.22f, backZ + 0.11f,
                usbX + 0.48f, cupY + 0.22f, backZ + 0.19f, CHROME_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, usbX - 0.36f, cupY - 0.12f, backZ + 0.16f,
                usbX + 0.36f, cupY + 0.12f, backZ + 0.21f, 0x07080A, light, overlay);
        Mesh.emitBoxUnits(pose, c, usbX - 0.24f, cupY - 0.03f, backZ + 0.17f,
                usbX + 0.24f, cupY + 0.03f, backZ + 0.22f, 0x353A42, light, overlay);
        Mesh.emitOffsetDisc(pose, c, at(usbX - 0.66f), at(cupY), 0.10f / 16f, at(backZ + 0.13f),
                0xFFA834, 1f, RenderLight.FULL_BRIGHT, overlay);

        float auxX = cupX + 0.18f;
        Mesh.emitOffsetCylinderShell(pose, c, at(auxX), at(cupY), 0.24f / 16f,
                at(backZ + 0.10f), at(backZ + 0.18f), POST_BRASS_RGB, light, overlay);
        Mesh.emitOffsetDisc(pose, c, at(auxX), at(cupY), 0.24f / 16f,
                at(backZ + 0.18f), POST_BRASS_RGB, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, at(auxX), at(cupY), 0.12f / 16f,
                at(backZ + 0.19f), 0x060708, 1f, light, overlay);

        float btnX = cupX + 1.18f;
        Mesh.emitBoxUnits(pose, c, btnX - 0.28f, cupY - 0.28f, backZ + 0.11f,
                btnX + 0.28f, cupY + 0.28f, backZ + 0.20f, 0x3C424C, light, overlay);

        if (interior) {
            Mesh.emitBoxUnits(pose, c, x0 + 0.22f, y0 + 0.12f, backZ - 0.72f,
                    x1 - 0.22f, y1 - 0.12f, backZ - 0.12f, PCB_GREEN_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupX - 2.30f, cupY - 0.90f, backZ - 2.15f,
                    cupX + 2.30f, cupY + 0.90f, backZ - 0.95f, 0x243448, light, overlay);
        }
    }

    private static void cornerScrews(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float x1, float y1,
                                     float z, float inset, int light, int overlay) {
        for (float sx : new float[]{x0 + inset, x1 - inset}) {
            for (float sy : new float[]{y0 + inset, y1 - inset}) {
                Mesh.emitOffsetDisc(pose, c, at(sx), at(sy), 0.13f / 16f, at(z + 0.01f), SCREW_RGB, 1f, light, overlay);
                Mesh.emitOffsetDisc(pose, c, at(sx), at(sy), 0.05f / 16f, at(z + 0.02f), 0x181A1E, 1f, light, overlay);
            }
        }
    }

    private static void heatsinkFins(PoseStack.Pose pose, VertexConsumer c, float x0, float x1, float y0, float y1,
                                     float z0, int fins, float depth, int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, x0, y0, z0, x1, y1, z0 + 0.05f, 0x0B0C0E, light, overlay);
        float span = x1 - x0;
        float step = span / Math.max(1, fins);
        float finW = step * 0.46f;
        for (int i = 0; i < fins; i++) {
            float fx = x0 + (i + 0.5f) * step;
            Mesh.emitBoxUnits(pose, c, fx - finW * 0.5f, y0 + 0.06f, z0 + 0.04f,
                    fx + finW * 0.5f, y1 - 0.06f, z0 + depth, 0x282C33, light, overlay);
        }
    }

    private static void knurledDial(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                    float radius, float depth, float angleDeg, int light, int overlay) {
        float x = at(cx), y = at(cy);
        float rOuter = radius / 16f;
        float rTop = (radius * 0.84f) / 16f;
        Mesh.emitOffsetCylinderShell(pose, c, x, y, rOuter, at(z0), at(z0 + depth * 0.72f),
                DIAL_BODY_RGB, light, overlay);
        Mesh.emitOffsetAnnulus(pose, c, x, y, rTop, rOuter, at(z0 + depth * 0.72f), 0x444B54, 1f, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, rTop, at(z0 + depth * 0.72f), at(z0 + depth),
                DIAL_CAP_RGB, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, rTop, at(z0 + depth), DIAL_CAP_RGB, 1f, light, overlay);
        float rad = (float) Math.toRadians(angleDeg);
        float dx = Mth.sin(rad), dy = Mth.cos(rad);
        float px = -dy, py = dx;
        float halfW = 0.065f / 16f;
        float len0 = 0.04f / 16f;
        float len1 = rTop * 0.86f;
        float pz = at(z0 + depth + 0.015f);
        Mesh.emitQuad(pose, c,
                x + dx * len0 - px * halfW, y + dy * len0 - py * halfW, pz,
                x + dx * len1 - px * halfW, y + dy * len1 - py * halfW, pz,
                x + dx * len1 + px * halfW, y + dy * len1 + py * halfW, pz,
                x + dx * len0 + px * halfW, y + dy * len0 + py * halfW, pz,
                POINTER_WHITE_RGB, 255, 0, 0, 1, light, overlay);
    }

    private static void xlrFemaleJack(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                      int light, int overlay) {
        float x = at(cx), y = at(cy);
        Mesh.emitBoxUnits(pose, c, cx - 0.72f, cy - 0.72f, z0, cx + 0.72f, cy + 0.72f, z0 + 0.08f,
                0x363B43, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.58f / 16f, at(z0 + 0.06f), at(z0 + 0.16f),
                0x4E555F, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.58f / 16f, at(z0 + 0.16f), 0x4E555F, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.44f / 16f, at(z0 + 0.17f), 0x101215, 1f, light, overlay);
        for (float[] pin : new float[][]{{-0.19f, 0.08f}, {0.19f, 0.08f}, {0.0f, -0.19f}}) {
            Mesh.emitOffsetDisc(pose, c, at(cx + pin[0]), at(cy + pin[1]), 0.09f / 16f,
                    at(z0 + 0.18f), POST_BRASS_RGB, 1f, light, overlay);
            Mesh.emitOffsetDisc(pose, c, at(cx + pin[0]), at(cy + pin[1]), 0.045f / 16f,
                    at(z0 + 0.19f), 0x050607, 1f, light, overlay);
        }
        Mesh.emitBoxUnits(pose, c, cx - 0.18f, cy + 0.52f, z0 + 0.08f, cx + 0.18f, cy + 0.74f, z0 + 0.20f,
                CHROME_RGB, light, overlay);
    }

    private static void connectorJack(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                    int light, int overlay) {
        float x = at(cx), y = at(cy);
        Mesh.emitBoxUnits(pose, c, cx - 0.64f, cy - 0.64f, z0, cx + 0.64f, cy + 0.64f, z0 + 0.08f,
                0x22262C, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.48f / 16f, at(z0 + 0.06f), at(z0 + 0.14f),
                0x2A3038, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.48f / 16f, at(z0 + 0.14f), CONNECTOR_BLUE_RGB, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.28f / 16f, at(z0 + 0.15f), 0x08090B, 1f, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - 0.12f, cy + 0.40f, z0 + 0.10f, cx + 0.12f, cy + 0.62f, z0 + 0.18f,
                CHROME_RGB, light, overlay);
    }

    private static void trsJack(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                int light, int overlay) {
        float x = at(cx), y = at(cy);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.34f / 16f, at(z0), at(z0 + 0.14f), CHROME_RGB, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.34f / 16f, at(z0 + 0.14f), CHROME_RGB, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.17f / 16f, at(z0 + 0.15f), 0x07080A, 1f, light, overlay);
    }

    private static void toggleSwitch(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                     boolean up, int light, int overlay) {
        float x = at(cx), y = at(cy);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.20f / 16f, at(z0), at(z0 + 0.10f), CHROME_RGB, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.20f / 16f, at(z0 + 0.10f), CHROME_RGB, 1f, light, overlay);
        float tipY = cy + (up ? 0.18f : -0.18f);
        Mesh.emitBoxUnits(pose, c, cx - 0.07f, Math.min(cy, tipY) - 0.05f, z0 + 0.08f,
                cx + 0.07f, Math.max(cy, tipY) + 0.05f, z0 + 0.28f, 0xC8D0D8, light, overlay);
    }

    private static void iecInlet(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                 int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, cx - 0.66f, cy - 0.48f, z0, cx + 0.66f, cy + 0.48f, z0 + 0.12f,
                0x0A0B0D, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - 0.36f, cy - 0.22f, z0 + 0.06f, cx - 0.23f, cy + 0.02f, z0 + 0.18f,
                POST_BRASS_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx + 0.23f, cy - 0.22f, z0 + 0.06f, cx + 0.36f, cy + 0.02f, z0 + 0.18f,
                POST_BRASS_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - 0.07f, cy + 0.04f, z0 + 0.06f, cx + 0.07f, cy + 0.28f, z0 + 0.18f,
                POST_BRASS_RGB, light, overlay);
    }

    private static void powerRocker(PoseStack.Pose pose, VertexConsumer c, float cx, float cy, float z0,
                                    int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, cx - 0.46f, cy - 0.32f, z0, cx + 0.46f, cy + 0.32f, z0 + 0.08f,
                0x111316, light, overlay);
        Mesh.emitBoxUnits(pose, c, cx - 0.36f, cy - 0.22f, z0 + 0.06f, cx + 0.36f, cy + 0.22f, z0 + 0.16f,
                POST_RED_RGB, light, overlay);
    }

    private static void rcaJack(PoseStack.Pose pose, VertexConsumer c, float px, float py, float z0,
                                int ringRgb, int light, int overlay) {
        float x = at(px), y = at(py);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.34f / 16f, at(z0), at(z0 + 0.16f), POST_BRASS_RGB, light,
                overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.28f / 16f, at(z0 + 0.16f), at(z0 + 0.34f), ringRgb, light,
                overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.28f / 16f, at(z0 + 0.34f), ringRgb, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.12f / 16f, at(z0 + 0.35f), 0x060708, 1f, light, overlay);
    }

    static void renderRecessedHandle(float wallX, boolean rightSide, float cy, float cz,
                                     float halfH, float halfZ, boolean interior,
                                     PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float dir = rightSide ? 1f : -1f;
        float rim = 0.28f;
        float depth = 0.85f;
        float outX = wallX + dir * 0.14f;
        float inX = wallX - dir * depth;
        float xLo = Math.min(wallX, outX), xHi = Math.max(wallX, outX);
        float pLo = Math.min(wallX, inX), pHi = Math.max(wallX, inX);
        float y0 = cy - halfH, y1 = cy + halfH;
        float z0 = cz - halfZ, z1 = cz + halfZ;
        float iy0 = y0 + rim, iy1 = y1 - rim;
        float iz0 = z0 + rim, iz1 = z1 - rim;

        Mesh.emitBoxUnits(pose, c, xLo, y1 - rim, z0, xHi, y1, z1, HANDLE_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, xLo, y0, z0, xHi, y0 + rim, z1, HANDLE_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, xLo, iy0, z0, xHi, iy1, iz0, HANDLE_RIM_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, xLo, iy0, iz1, xHi, iy1, z1, HANDLE_RIM_RGB, light, overlay);

        if (rightSide) {
            Mesh.emitBoxUnits(pose, c, pLo, iy0, iz0, pLo + 0.16f, iy1, iz1, HANDLE_CUP_RGB, light, overlay);
        } else {
            Mesh.emitBoxUnits(pose, c, pHi - 0.16f, iy0, iz0, pHi, iy1, iz1, HANDLE_CUP_RGB, light, overlay);
        }
        Mesh.emitBoxUnits(pose, c, pLo, iy0, iz0, pHi, iy0 + 0.14f, iz1, HANDLE_CUP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, pLo, iy1 - 0.14f, iz0, pHi, iy1, iz1, HANDLE_CUP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, pLo, iy0, iz0, pHi, iy1, iz0 + 0.14f, HANDLE_CUP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, pLo, iy0, iz1 - 0.14f, pHi, iy1, iz1, HANDLE_CUP_RGB, light, overlay);

        float barX0 = Math.min(wallX - dir * 0.36f, wallX + dir * 0.08f);
        float barX1 = Math.max(wallX - dir * 0.36f, wallX + dir * 0.08f);
        Mesh.emitBoxUnits(pose, c, barX0, cy - 0.24f, iz0, barX1, cy + 0.24f, iz1, HANDLE_BAR_RGB, light, overlay);

        if (interior) {
            float cupOuterLo = rightSide ? pLo - 0.12f : wallX;
            float cupOuterHi = rightSide ? wallX : pHi + 0.12f;
            Mesh.emitBoxUnits(pose, c, cupOuterLo, y0, z0, cupOuterHi, y1, z0 + 0.12f, HANDLE_RIM_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, cupOuterLo, y0, z1 - 0.12f, cupOuterHi, y1, z1, HANDLE_RIM_RGB, light, overlay);
        }
    }

    static void renderFlushPassiveRadiatorStatic(float wallX, boolean rightSide, float cy, float cz,
                                                 float radiusUnits, boolean interior,
                                                 PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        poseStack.pushPose();
        poseStack.translate(at(wallX), at(cy), at(cz));
        poseStack.mulPose(Axis.YP.rotationDegrees(rightSide ? -90f : 90f));
        float rOuter = radiusUnits / 16f;
        float rGroove = rOuter * 0.90f;
        float zFlush = 0f;
        float zGroove = 0.24f / 16f;
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            Mesh.emitOffsetAnnulus(pose, c, 0f, 0f, rGroove, rOuter, -0.05f / 16f, PASSIVE_RIM_RGB, -1f, light,
                    overlay);
            Mesh.emitOffsetCylinderShell(pose, c, 0f, 0f, rOuter, -0.05f / 16f, 0.12f / 16f, PASSIVE_RIM_RGB, light,
                    overlay);
            Mesh.emitOffsetCylinderShell(pose, c, 0f, 0f, rGroove, -0.05f / 16f, zGroove, -1f, PASSIVE_SURROUND_RGB,
                    light, overlay);
            if (!interior) {
                Mesh.emitOffsetDisc(pose, c, 0f, 0f, rGroove, zGroove + 0.35f / 16f, 0x08090B, -1f, light, overlay);
            } else {
                float k = passiveScale(radiusUnits);
                float spiderZ = PASSIVE_SURROUND_Z
                        + (WooferKinematics.atExcursion(0f).spiderOuterZ() - WooferKinematics.SURROUND_OUTER_Z) * k;
                float spiderLandingR = WooferKinematics.SPIDER_OUTER_RADIUS * k;
                Mesh.emitOffsetAnnulus(pose, c, 0f, 0f, spiderLandingR * 0.88f, spiderLandingR, spiderZ,
                        0x343B43, 1f, light, overlay);
                Mesh.emitOffsetAnnulus(pose, c, 0f, 0f, spiderLandingR * 0.88f, spiderLandingR, spiderZ - 0.06f / 16f,
                        0x343B43, -1f, light, overlay);
                for (int i = 0; i < 4; i++) {
                    float a = (float) (Math.PI * 0.25 + i * Math.PI * 0.5);
                    float cs = Mth.cos(a), sn = Mth.sin(a);
                    Mesh.emitTaperedBeam(pose, c,
                            cs * rGroove, sn * rGroove, zFlush + 0.08f / 16f, 0.14f / 16f, 0.10f / 16f,
                            cs * spiderLandingR, sn * spiderLandingR, spiderZ, 0.11f / 16f, 0.09f / 16f,
                            cs, sn, 0x343B43, light, overlay, overlay);
                }
            }
        }));
        poseStack.popPose();
    }

    private static void rearBindingPost(PoseStack.Pose pose, VertexConsumer c, float px, float py, float z0,
                                        int rgb, int light, int overlay) {
        float x = at(px), y = at(py);
        float zNut = at(z0 + 0.16f), zCap = at(z0 + 0.54f), zStart = at(z0);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.36f / 16f, zStart, zNut, POST_BRASS_RGB, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, c, x, y, 0.30f / 16f, zNut, zCap, rgb, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.30f / 16f, zCap, rgb, 1f, light, overlay);
        Mesh.emitOffsetDisc(pose, c, x, y, 0.10f / 16f, zCap + 0.001f, 0x050506, 1f, light, overlay);
    }

    static void renderWoodBox(SpeakerFinish finish, float x0, float y0, float z0, float x1, float y1, float z1,
                              GeometrySink sink, int light, int overlay) {
        TextureAtlasSprite wood = sideSprite(finish.casingBlock());
        RenderType type = finish.isTransparent()
                ? SoundstageRenderTypes.glass(TextureAtlas.LOCATION_BLOCKS)
                : AtlasSprites.CUTOUT;
        sink.emit(type, (pose, consumer) ->
                box(pose, consumer, wood, x0, y0, z0, x1, y1, z1, light, overlay));
    }

    static void renderWoodBoxWithRearPorts(SpeakerFinish finish, float x0, float y0, float z0,
                                           float x1, float y1, float z1, RearPort[] ports,
                                           GeometrySink sink, int light, int overlay) {
        TextureAtlasSprite wood = sideSprite(finish.casingBlock());
        RenderType type = finish.isTransparent()
                ? SoundstageRenderTypes.glass(TextureAtlas.LOCATION_BLOCKS)
                : AtlasSprites.CUTOUT;
        sink.emit(type, (pose, consumer) -> {
            face(pose, consumer, wood, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0,
                    16 - x1, 16 - y1, 16 - x0, 16 - y0, 0, 0, -1, light, overlay);
            backWallWithHoles(pose, consumer, wood, x0, y0, x1, y1, z1, ports, null, light, overlay);
            face(pose, consumer, wood, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1,
                    z0, y0, z1, y1, 1, 0, 0, light, overlay);
            face(pose, consumer, wood, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0,
                    z0, y0, z1, y1, -1, 0, 0, light, overlay);
            face(pose, consumer, wood, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0,
                    x0, z0, x1, z1, 0, 1, 0, light, overlay);
            face(pose, consumer, wood, x1, y0, z0, x1, y0, z1, x0, y0, z1, x0, y0, z0,
                    x0, z0, x1, z1, 0, -1, 0, light, overlay);
        });
    }

    static void renderCheek(SpeakerFinish finish, float x0, float y0, float z0, float x1, float y1, float z1,
                            boolean innerAtMaxX, GeometrySink sink, int light, int overlay) {
        TextureAtlasSprite wood = sideSprite(finish.casingBlock());
        RenderType type = finish.isTransparent()
                ? SoundstageRenderTypes.glass(TextureAtlas.LOCATION_BLOCKS)
                : AtlasSprites.CUTOUT;
        sink.emit(type, (pose, consumer) ->
                cheek(pose, consumer, wood, x0, y0, z0, x1, y1, z1, innerAtMaxX, !finish.isTransparent(),
                        light, overlay));
    }

    private static void cheek(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                              float x0, float y0, float z0, float x1, float y1, float z1, boolean innerAtMaxX,
                              boolean bottom, int light, int overlay) {
        face(pose, c, s, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, 16 - x1, 16 - y1, 16 - x0, 16 - y0, 0, 0, -1,
                light, overlay);
        face(pose, c, s, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, 16 - y1, x1, 16 - y0, 0, 0, 1,
                light, overlay);
        if (innerAtMaxX) {
            face(pose, c, s, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, z0, y0, z1, y1, -1, 0, 0, light, overlay);
        } else {
            face(pose, c, s, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, z0, y0, z1, y1, 1, 0, 0, light, overlay);
        }
        face(pose, c, s, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, z0, x1, z1, 0, 1, 0, light, overlay);
        if (bottom) {
            face(pose, c, s, x1, y0, z0, x1, y0, z1, x0, y0, z1, x0, y0, z0, x0, z0, x1, z1, 0, -1, 0, light, overlay);
        }
    }

    private static void casing(PoseStack.Pose pose, VertexConsumer c, Layout l,
                               TextureAtlasSprite s, WallCutouts cutouts, int light, int overlay) {
        float x0 = l.x0(), y0 = l.y0(), z0 = l.z0(), x1 = l.x1(), y1 = l.y1(), z1 = l.stepZ();
        float b = OUTER_BEVEL, zs = z0 + b;
        SideCutout sideCutout = cutouts.sideCutout();
        SideRectCutout[] sideHandles = cutouts.sideHandles();
        RearPort[] rearPorts = cutouts.rearPorts();
        Hole rearHole = cutouts.rearDriverHole();
        boolean hasHandles = sideHandles != null && sideHandles.length > 0;
        if (sideCutout != null && sideCutout.rightSide()) {
            sideWallWithHole(pose, c, s, x1, true, y0, y1, zs, z1, sideCutout.cy(), sideCutout.cz(),
                    sideCutout.radius(), light, overlay);
        } else if (hasHandles) {
            sideWallWithRectCutouts(pose, c, s, x1, true, y0, y1, zs, z1, sideHandles, light, overlay);
        } else {
            face(pose, c, s, x1, y0, zs, x1, y1, zs, x1, y1, z1, x1, y0, z1, zs, y0, z1, y1, 1, 0, 0, light, overlay);
        }
        if (sideCutout != null && !sideCutout.rightSide()) {
            sideWallWithHole(pose, c, s, x0, false, y0, y1, zs, z1, sideCutout.cy(), sideCutout.cz(),
                    sideCutout.radius(), light, overlay);
        } else if (hasHandles) {
            sideWallWithRectCutouts(pose, c, s, x0, false, y0, y1, zs, z1, sideHandles, light, overlay);
        } else {
            face(pose, c, s, x0, y0, z1, x0, y1, z1, x0, y1, zs, x0, y0, zs, zs, y0, z1, y1, -1, 0, 0, light, overlay);
        }
        if (((rearPorts != null && rearPorts.length > 0) || rearHole != null) && !l.stepped()) {
            backWallWithHoles(pose, c, s, x0, y0, x1, y1, z1, rearPorts, rearHole, light, overlay);
        } else {
            face(pose, c, s, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, x0, y0, x1, y1, 0, 0, 1, light, overlay);
        }
        face(pose, c, s, x0, y1, zs, x0, y1, z1, x1, y1, z1, x1, y1, zs, x0, zs, x1, z1, 0, 1, 0, light, overlay);
        face(pose, c, s, x1, y0, zs, x1, y0, z1, x0, y0, z1, x0, y0, zs, x0, zs, x1, z1, 0, -1, 0, light, overlay);

        float f = l.frame();
        float ix0 = x0 + f, ix1 = x1 - f, iy0 = y0 + f, iy1 = y1 - f, bz = l.baffleZ();
        float o = OPENING_BEVEL;
        ring(pose, c, s, x0 + b, y0 + b, x1 - b, y1 - b, ix0 - o, iy0 - o, ix1 + o, iy1 + o, z0, z0, light, overlay);
        ring(pose, c, s, x0, y0, x1, y1, x0 + b, y0 + b, x1 - b, y1 - b, zs, z0, light, overlay);
        ring(pose, c, s, ix0 - o, iy0 - o, ix1 + o, iy1 + o, ix0, iy0, ix1, iy1, z0, z0 + o, light, overlay);
        recessWalls(pose, c, s, ix0, iy0, ix1, iy1, z0 + o, bz, light, overlay);
    }

    private static void backWallWithHoles(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                          float x0, float y0, float x1, float y1, float z,
                                          RearPort[] ports, Hole rearHole, int light, int overlay) {
        boolean hasPorts = ports != null && ports.length > 0;
        if (!hasPorts && rearHole == null) {
            face(pose, c, s, x1, y0, z, x1, y1, z, x0, y1, z, x0, y0, z, x0, y0, x1, y1, 0, 0, 1, light, overlay);
            return;
        }
        WallUv wall = new WallUv(x0, x1, false, y0, y1);
        TreeSet<Float> xs = new TreeSet<>(List.of(x0, x1));
        TreeSet<Float> ys = new TreeSet<>(List.of(y0, y1));
        if (hasPorts) {
            for (RearPort p : ports) {
                float r = p.radius() * 0.78f;
                xs.add(Mth.clamp(p.x() - r, x0, x1));
                xs.add(Mth.clamp(p.x() + r, x0, x1));
                ys.add(Mth.clamp(p.y() - r, y0, y1));
                ys.add(Mth.clamp(p.y() + r, y0, y1));
            }
        }
        if (rearHole != null) {
            xs.add(Mth.clamp(rearHole.x() - rearHole.boundX(), x0, x1));
            xs.add(Mth.clamp(rearHole.x() + rearHole.boundX(), x0, x1));
            ys.add(Mth.clamp(rearHole.y() - rearHole.boundY(), y0, y1));
            ys.add(Mth.clamp(rearHole.y() + rearHole.boundY(), y0, y1));
        }
        Float[] xa = xs.toArray(new Float[0]);
        Float[] ya = ys.toArray(new Float[0]);
        for (int i = 0; i < xa.length - 1; i++) {
            for (int j = 0; j < ya.length - 1; j++) {
                float mx = (xa[i] + xa[i + 1]) * 0.5f, my = (ya[j] + ya[j + 1]) * 0.5f;
                boolean covered = false;
                if (hasPorts) {
                    for (RearPort p : ports) {
                        float r = p.radius() * 0.78f;
                        covered |= Math.abs(mx - p.x()) < r && Math.abs(my - p.y()) < r;
                    }
                }
                if (rearHole != null) {
                    covered |= Math.abs(mx - rearHole.x()) < rearHole.boundX()
                            && Math.abs(my - rearHole.y()) < rearHole.boundY();
                }
                if (!covered) {
                    face(pose, c, s, xa[i + 1], ya[j], z, xa[i + 1], ya[j + 1], z, xa[i], ya[j + 1], z,
                            xa[i], ya[j], z, wall.u(xa[i + 1]), wall.v(ya[j + 1]), wall.u(xa[i]), wall.v(ya[j]),
                            0, 0, 1, light, overlay);
                }
            }
        }
        if (hasPorts) {
            for (RearPort p : ports) {
                float r = p.radius() * 0.78f;
                emitBackHoleRim(pose, c, s, Hole.circle(p.x(), p.y(), r, r), z, wall, light, overlay);
            }
        }
        if (rearHole != null) {
            emitBackHoleRim(pose, c, s, rearHole, z, wall, light, overlay);
        }
    }

    private static void emitBackHoleRim(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                        Hole h, float z, WallUv wall, int light, int overlay) {
        float hx = h.x(), hy = h.y();
        for (int seg = 0; seg < HOLE_SEGMENTS; seg++) {
            float a0 = (float) (Math.PI * 2.0 * seg / HOLE_SEGMENTS);
            float a1 = (float) (Math.PI * 2.0 * (seg + 1) / HOLE_SEGMENTS);
            float[] i0 = holePoint(h, a0), i1 = holePoint(h, a1);
            float[] o0 = squarePoint(h, i0), o1 = squarePoint(h, i1);
            float ax = hx + i0[0], ay = hy + i0[1], bx = hx + o0[0], byp = hy + o0[1];
            float cx = hx + o1[0], cyp = hy + o1[1], dx = hx + i1[0], dyp = hy + i1[1];
            emitTexturedQuad(pose, c, s, ax, ay, z, bx, byp, z, cx, cyp, z, dx, dyp, z,
                    wall.u(ax), wall.v(ay), wall.u(bx), wall.v(byp), wall.u(cx), wall.v(cyp), wall.u(dx), wall.v(dyp),
                    0, 0, 1, light, overlay);
        }
    }

    private static void sideWallWithRectCutouts(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                                float x, boolean rightSide, float y0, float y1, float z0, float z1,
                                                SideRectCutout[] shs, int light, int overlay) {
        float nx = rightSide ? 1f : -1f;
        WallUv wall = new WallUv(z0, z1, rightSide, y0, y1);
        TreeSet<Float> ys = new TreeSet<>(List.of(y0, y1));
        TreeSet<Float> zs = new TreeSet<>(List.of(z0, z1));
        for (SideRectCutout sh : shs) {
            ys.add(Mth.clamp(sh.cy() - sh.halfH() + 0.24f, y0, y1));
            ys.add(Mth.clamp(sh.cy() + sh.halfH() - 0.24f, y0, y1));
            zs.add(Mth.clamp(sh.cz() - sh.halfZ() + 0.24f, z0, z1));
            zs.add(Mth.clamp(sh.cz() + sh.halfZ() - 0.24f, z0, z1));
        }
        Float[] ya = ys.toArray(new Float[0]);
        Float[] za = zs.toArray(new Float[0]);
        for (int i = 0; i < ya.length - 1; i++) {
            for (int j = 0; j < za.length - 1; j++) {
                float my = (ya[i] + ya[i + 1]) * 0.5f, mz = (za[j] + za[j + 1]) * 0.5f;
                boolean covered = false;
                for (SideRectCutout sh : shs) {
                    covered |= Math.abs(my - sh.cy()) < sh.halfH() - 0.24f
                            && Math.abs(mz - sh.cz()) < sh.halfZ() - 0.24f;
                }
                if (!covered) {
                    emitSideRect(pose, c, s, x, rightSide, ya[i], ya[i + 1], za[j], za[j + 1], nx, wall, light,
                            overlay);
                }
            }
        }
    }

    private static void sideWallWithHole(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                         float x, boolean rightSide, float y0, float y1, float z0, float z1,
                                         float hy, float hz, float r, int light, int overlay) {
        float lz = Mth.clamp(hz - r, z0, z1), rz = Mth.clamp(hz + r, z0, z1);
        float by = Mth.clamp(hy - r, y0, y1), ty = Mth.clamp(hy + r, y0, y1);
        float nx = rightSide ? 1f : -1f;
        WallUv wall = new WallUv(z0, z1, rightSide, y0, y1);
        if (by > y0) emitSideRect(pose, c, s, x, rightSide, y0, by, z0, z1, nx, wall, light, overlay);
        if (y1 > ty) emitSideRect(pose, c, s, x, rightSide, ty, y1, z0, z1, nx, wall, light, overlay);
        if (lz > z0) emitSideRect(pose, c, s, x, rightSide, by, ty, z0, lz, nx, wall, light, overlay);
        if (z1 > rz) emitSideRect(pose, c, s, x, rightSide, by, ty, rz, z1, nx, wall, light, overlay);
        Hole h = Hole.circle(hz, hy, r, r);
        for (int seg = 0; seg < HOLE_SEGMENTS; seg++) {
            float a0 = (float) (Math.PI * 2.0 * seg / HOLE_SEGMENTS);
            float a1 = (float) (Math.PI * 2.0 * (seg + 1) / HOLE_SEGMENTS);
            float[] i0 = holePoint(h, a0), i1 = holePoint(h, a1);
            float[] o0 = squarePoint(h, i0), o1 = squarePoint(h, i1);
            float az = hz + i0[0], ay = hy + i0[1], bz = hz + o0[0], byp = hy + o0[1];
            float cz = hz + o1[0], cyp = hy + o1[1], dz = hz + i1[0], dyp = hy + i1[1];
            emitTexturedQuad(pose, c, s, x, ay, az, x, byp, bz, x, cyp, cz, x, dyp, dz,
                    wall.u(az), wall.v(ay), wall.u(bz), wall.v(byp), wall.u(cz), wall.v(cyp), wall.u(dz),
                    wall.v(dyp), nx, 0, 0, light, overlay);
        }
    }

    private static void emitSideRect(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                     float x, boolean rightSide, float y0, float y1, float z0, float z1,
                                     float nx, WallUv wall, int light, int overlay) {
        float zA = rightSide ? z0 : z1, zC = rightSide ? z1 : z0;
        face(pose, c, s, x, y0, zA, x, y1, zA, x, y1, zC, x, y0, zC, wall.u(zA), wall.v(y1), wall.u(zC), wall.v(y0),
                nx, 0, 0, light, overlay);
    }

    // Where a wall's texture lies across the whole wall, as its uncut face maps it, so a cut wall's pieces line up.
    private record WallUv(float hMin, float hMax, boolean flipH, float yMin, float yMax) {
        float u(float h) {
            return flipH ? hMin + hMax - h : h;
        }

        float v(float y) {
            return yMin + yMax - y;
        }
    }

    private static void emitTexturedQuad(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                         float ax, float ay, float az, float bx, float by, float bz,
                                         float cx, float cy, float cz, float dx, float dy, float dz,
                                         float au, float av, float bu, float bv, float cu, float cv, float du, float dv,
                                         float nx, float ny, float nz, int light, int overlay) {
        // Wound by its normal, as Mesh.emitQuad is; each corner keeps its own texture coordinates.
        vertex(pose, c, ax, ay, az, spriteU(s, au), spriteV(s, av), nx, ny, nz, light, overlay);
        if (Mesh.windsWith(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, nx, ny, nz)) {
            vertex(pose, c, bx, by, bz, spriteU(s, bu), spriteV(s, bv), nx, ny, nz, light, overlay);
            vertex(pose, c, cx, cy, cz, spriteU(s, cu), spriteV(s, cv), nx, ny, nz, light, overlay);
            vertex(pose, c, dx, dy, dz, spriteU(s, du), spriteV(s, dv), nx, ny, nz, light, overlay);
        } else {
            vertex(pose, c, dx, dy, dz, spriteU(s, du), spriteV(s, dv), nx, ny, nz, light, overlay);
            vertex(pose, c, cx, cy, cz, spriteU(s, cu), spriteV(s, cv), nx, ny, nz, light, overlay);
            vertex(pose, c, bx, by, bz, spriteU(s, bu), spriteV(s, bv), nx, ny, nz, light, overlay);
        }
    }

    private static float spriteU(TextureAtlasSprite s, float units) {
        float w = units - Mth.floor(units / 16f) * 16f;
        //? if <1.21 {
        /*return s.getU(w);
        *///?} else {
        return s.getU(w / 16f);
        //?}
    }

    private static float spriteV(TextureAtlasSprite s, float units) {
        float w = units - Mth.floor(units / 16f) * 16f;
        //? if <1.21 {
        /*return s.getV(w);
        *///?} else {
        return s.getV(w / 16f);
        //?}
    }

    private static void recessWalls(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                    float ix0, float iy0, float ix1, float iy1, float zFront, float zBack,
                                    int light, int overlay) {
        if (zBack <= zFront + 0.001f) return;
        face(pose, c, s, ix0, iy0, zFront, ix0, iy1, zFront, ix0, iy1, zBack, ix0, iy0, zBack,
                zFront, iy0, zBack, iy1, 1, 0, 0, light, overlay);
        face(pose, c, s, ix1, iy0, zBack, ix1, iy1, zBack, ix1, iy1, zFront, ix1, iy0, zFront,
                zFront, iy0, zBack, iy1, -1, 0, 0, light, overlay);
        face(pose, c, s, ix0, iy1, zBack, ix1, iy1, zBack, ix1, iy1, zFront, ix0, iy1, zFront,
                ix0, zFront, ix1, zBack, 0, -1, 0, light, overlay);
        face(pose, c, s, ix0, iy0, zFront, ix1, iy0, zFront, ix1, iy0, zBack, ix0, iy0, zBack,
                ix0, zFront, ix1, zBack, 0, 1, 0, light, overlay);
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                             float ox0, float oy0, float ox1, float oy1,
                             float ix0, float iy0, float ix1, float iy1, float zo, float zi,
                             int light, int overlay) {
        float slope = Math.abs(zi - zo) > 0.001f ? 0.7f : 0f;
        float nz = zi == zo ? -1f : -0.7f;
        face(pose, c, s, ox0, oy0, zo, ox0, oy1, zo, ix0, iy1, zi, ix0, iy0, zi, 16 - ix0, 16 - oy1, 16 - ox0, 16 - oy0,
                zi < zo ? -slope : slope, 0, nz, light, overlay);
        face(pose, c, s, ix1, iy0, zi, ix1, iy1, zi, ox1, oy1, zo, ox1, oy0, zo, 16 - ox1, 16 - oy1, 16 - ix1, 16 - oy0,
                zi < zo ? slope : -slope, 0, nz, light, overlay);
        face(pose, c, s, ix0, iy1, zi, ox0, oy1, zo, ox1, oy1, zo, ix1, iy1, zi, 16 - ox1, 16 - oy1, 16 - ox0, 16 - iy1,
                0, zi < zo ? slope : -slope, nz, light, overlay);
        face(pose, c, s, ox0, oy0, zo, ix0, iy0, zi, ix1, iy0, zi, ox1, oy0, zo, 16 - ox1, 16 - iy0, 16 - ox0, 16 - oy0,
                0, zi < zo ? -slope : slope, nz, light, overlay);
    }

    private static void bevelledPanel(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                      float x0, float y0, float z0, float x1, float y1, float z1, float bevel,
                                      int light, int overlay) {
        float zb = z0 + bevel;
        face(pose, c, s, x1 - bevel, y0 + bevel, z0, x1 - bevel, y1 - bevel, z0, x0 + bevel, y1 - bevel, z0,
                x0 + bevel, y0 + bevel, z0, 16 - x1, 16 - y1, 16 - x0, 16 - y0, 0, 0, -1, light, overlay);
        ring(pose, c, s, x0, y0, x1, y1, x0 + bevel, y0 + bevel, x1 - bevel, y1 - bevel, zb, z0, light, overlay);
        face(pose, c, s, x1, y0, zb, x1, y1, zb, x1, y1, z1, x1, y0, z1, zb, y0, z1, y1, 1, 0, 0, light, overlay);
        face(pose, c, s, x0, y0, z1, x0, y1, z1, x0, y1, zb, x0, y0, zb, zb, y0, z1, y1, -1, 0, 0, light, overlay);
        face(pose, c, s, x0, y1, zb, x0, y1, z1, x1, y1, z1, x1, y1, zb, x0, zb, x1, z1, 0, 1, 0, light, overlay);
        face(pose, c, s, x1, y0, zb, x1, y0, z1, x0, y0, z1, x0, y0, zb, x0, zb, x1, z1, 0, -1, 0, light, overlay);
    }

    private static void box(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            int light, int overlay) {
        face(pose, c, s, x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0, 16 - x1, 16 - y1, 16 - x0, 16 - y0, 0, 0, -1,
                light, overlay);
        face(pose, c, s, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, 16 - y1, x1, 16 - y0, 0, 0, 1,
                light, overlay);
        face(pose, c, s, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, z0, y0, z1, y1, 1, 0, 0, light, overlay);
        face(pose, c, s, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, z0, y0, z1, y1, -1, 0, 0, light, overlay);
        face(pose, c, s, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, z0, x1, z1, 0, 1, 0, light, overlay);
        face(pose, c, s, x1, y0, z0, x1, y0, z1, x0, y0, z1, x0, y0, z0, x0, z0, x1, z1, 0, -1, 0, light, overlay);
    }

    private static void face(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float u0, float v0, float u1, float v1,
                             float nx, float ny, float nz, int light, int overlay) {
        // The ranges say which part of the texture the face covers; the corners' order says which way round.
        float loU = Math.min(u0, u1), hiU = Math.max(u0, u1), loV = Math.min(v0, v1), hiV = Math.max(v0, v1);
        boolean uLeft = FaceUv.uRunsLeft(nx, ny, nz, dx - ax, dy - ay, dz - az);
        boolean vUp = FaceUv.vRunsUp(nx, ny, nz, ax - bx, ay - by, az - bz);
        u0 = uLeft ? hiU : loU;
        u1 = uLeft ? loU : hiU;
        v0 = vUp ? hiV : loV;
        v1 = vUp ? loV : hiV;
        if (u0 >= 0f && u0 <= 16f && u1 >= 0f && u1 <= 16f && v0 >= 0f && v0 <= 16f && v1 >= 0f && v1 <= 16f) {
            emitFace(pose, c, s, ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz,
                    u0, v0, u1, v1, nx, ny, nz, light, overlay);
            return;
        }
        float uMin = Math.min(u0, u1), uMax = Math.max(u0, u1), uSpan = u1 - u0;
        float vMin = Math.min(v0, v1), vMax = Math.max(v0, v1), vSpan = v1 - v0;
        int firstU = Math.abs(uSpan) < 1e-5f ? 0 : Mth.floor(uMin / 16f);
        int lastU = Math.abs(uSpan) < 1e-5f ? 0 : Mth.floor((uMax - 1e-4f) / 16f);
        int firstV = Math.abs(vSpan) < 1e-5f ? 0 : Mth.floor(vMin / 16f);
        int lastV = Math.abs(vSpan) < 1e-5f ? 0 : Mth.floor((vMax - 1e-4f) / 16f);
        for (int tu = firstU; tu <= lastU; tu++) {
            float uLo = tu * 16f, uHi = uLo + 16f;
            float ua0, ua1, lu0, lu1;
            if (Math.abs(uSpan) < 1e-5f) {
                ua0 = 0f; ua1 = 1f;
                lu0 = lu1 = u0 - Mth.floor(u0 / 16f) * 16f;
            } else {
                float sA = Math.max(uMin, uLo), sB = Math.min(uMax, uHi);
                if (sB - sA < 1e-4f) continue;
                float fA = (sA - u0) / uSpan, fB = (sB - u0) / uSpan;
                ua0 = Math.min(fA, fB); ua1 = Math.max(fA, fB);
                lu0 = Mth.lerp(ua0, u0, u1) - uLo;
                lu1 = Mth.lerp(ua1, u0, u1) - uLo;
            }
            for (int tv = firstV; tv <= lastV; tv++) {
                float vLo = tv * 16f, vHi = vLo + 16f;
                float va0, va1, lv0, lv1;
                if (Math.abs(vSpan) < 1e-5f) {
                    va0 = 0f; va1 = 1f;
                    lv0 = lv1 = v0 - Mth.floor(v0 / 16f) * 16f;
                } else {
                    float sA = Math.max(vMin, vLo), sB = Math.min(vMax, vHi);
                    if (sB - sA < 1e-4f) continue;
                    float fA = (sA - v0) / vSpan, fB = (sB - v0) / vSpan;
                    va0 = Math.min(fA, fB); va1 = Math.max(fA, fB);
                    lv0 = Mth.lerp(va0, v0, v1) - vLo;
                    lv1 = Mth.lerp(va1, v0, v1) - vLo;
                }
                emitFace(pose, c, s,
                        bilerp(ua0, va1, bx, cx, ax, dx), bilerp(ua0, va1, by, cy, ay, dy),
                        bilerp(ua0, va1, bz, cz, az, dz),
                        bilerp(ua0, va0, bx, cx, ax, dx), bilerp(ua0, va0, by, cy, ay, dy),
                        bilerp(ua0, va0, bz, cz, az, dz),
                        bilerp(ua1, va0, bx, cx, ax, dx), bilerp(ua1, va0, by, cy, ay, dy),
                        bilerp(ua1, va0, bz, cz, az, dz),
                        bilerp(ua1, va1, bx, cx, ax, dx), bilerp(ua1, va1, by, cy, ay, dy),
                        bilerp(ua1, va1, bz, cz, az, dz),
                        lu0, lv0, lu1, lv1, nx, ny, nz, light, overlay);
            }
        }
    }

    private static float bilerp(float tu, float tv, float topLeft, float topRight, float botLeft, float botRight) {
        return Mth.lerp(tv, Mth.lerp(tu, topLeft, topRight), Mth.lerp(tu, botLeft, botRight));
    }

    private static void emitFace(PoseStack.Pose pose, VertexConsumer c, TextureAtlasSprite s,
                                 float ax, float ay, float az, float bx, float by, float bz,
                                 float cx, float cy, float cz, float dx, float dy, float dz,
                                 float u0, float v0, float u1, float v1,
                                 float nx, float ny, float nz, int light, int overlay) {
        //? if <1.21 {
        /*float su0 = s.getU(u0), su1 = s.getU(u1);
        float sv0 = s.getV(v0), sv1 = s.getV(v1);
        *///?} else {
        float su0 = s.getU(u0 / 16f), su1 = s.getU(u1 / 16f);
        float sv0 = s.getV(v0 / 16f), sv1 = s.getV(v1 / 16f);
        //?}
        vertex(pose, c, ax, ay, az, su0, sv1, nx, ny, nz, light, overlay);
        if (Mesh.windsWith(ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, nx, ny, nz)) {
            vertex(pose, c, bx, by, bz, su0, sv0, nx, ny, nz, light, overlay);
            vertex(pose, c, cx, cy, cz, su1, sv0, nx, ny, nz, light, overlay);
            vertex(pose, c, dx, dy, dz, su1, sv1, nx, ny, nz, light, overlay);
        } else {
            vertex(pose, c, dx, dy, dz, su1, sv1, nx, ny, nz, light, overlay);
            vertex(pose, c, cx, cy, cz, su1, sv0, nx, ny, nz, light, overlay);
            vertex(pose, c, bx, by, bz, su0, sv0, nx, ny, nz, light, overlay);
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer c, float x, float y, float z,
                               float u, float v, float nx, float ny, float nz, int light, int overlay) {
        c.addVertex(pose.pose(), at(x), at(y), at(z))
                .setColor(255, 255, 255, 255)
                .setUv(u, v).setOverlay(overlay).setLight(light);
        Mesh.applyNormal(c, pose, nx, ny, nz);
    }

    private static TextureAtlasSprite sideSprite(Block block) {
        //? if >=26.1 {
        /*return Minecraft.getInstance().getModelManager().getBlockStateModelSet()
                .getParticleMaterial(block.defaultBlockState()).sprite();
        *///?} else {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper()
                .getParticleIcon(block.defaultBlockState());
        //?}
    }

    static float at(float blockUnits) {
        float v = blockUnits / 16f - 0.5f;
        if (Math.abs(v + 0.5f) < 1e-4f) return -0.5f + SURFACE_EPSILON;
        if (Math.abs(v - 0.5f) < 1e-4f) return 0.5f - SURFACE_EPSILON;
        if (Math.abs(v - 1.5f) < 1e-4f) return 1.5f - SURFACE_EPSILON;
        if (Math.abs(v - 2.5f) < 1e-4f) return 2.5f - SURFACE_EPSILON;
        if (Math.abs(v - 3.5f) < 1e-4f) return 3.5f - SURFACE_EPSILON;
        return v;
    }

    private static final float SURFACE_EPSILON = 0.001f;

    private static final float PASSIVE_GROOVE = 0.90f;
    private static final float PASSIVE_SURROUND_Z = 0.16f / 16f;
    private static final float PASSIVE_FACE_RISE = 0.0058f;
    private static final float PASSIVE_PLATE_THICKNESS = 0.029f;
    private static final float PASSIVE_BEVEL_RADIUS = 0.3115f;
    private static final float PASSIVE_STEM_PAST = 0.036f;
    private static final float PASSIVE_MASS_GAP = 0.026f;
    private static final float PASSIVE_BRASS_LENGTH = 0.070f;
    private static final float PASSIVE_STEEL_LENGTH = 0.064f;
    private static final float PASSIVE_BRASS_RADIUS = 0.204f;
    private static final float PASSIVE_STEEL_RADIUS = 0.166f;
    private static final float PASSIVE_STUD_RADIUS = 0.054f;
    private static final float PASSIVE_STUD_LENGTH = 0.051f;

    static float passiveScale(float radiusUnits) {
        return PASSIVE_GROOVE * radiusUnits / 16f / WooferKinematics.SURROUND_OUTER_HALF;
    }

    static void renderFlushPassiveRadiatorDynamic(float wallX, boolean rightSide, float cy, float cz,
                                                  float radiusUnits, float excursion, boolean interior,
                                                  PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        float k = passiveScale(radiusUnits);
        poseStack.pushPose();
        poseStack.translate(at(wallX), at(cy), at(cz));
        poseStack.mulPose(Axis.YP.rotationDegrees(rightSide ? -90f : 90f));
        poseStack.translate(0f, 0f, PASSIVE_SURROUND_Z - WooferKinematics.SURROUND_OUTER_Z * k);
        poseStack.scale(k, k, k);
        WooferRenderer.renderMovingPart(WooferRenderer.Part.PASSIVE_RADIATOR, interior, excursion, poseStack, sink,
                light, overlay);
        poseStack.popPose();
    }

    static void emitPassiveAssembly(PoseStack.Pose pose, VertexConsumer c, WooferKinematics.Pose woofer,
                                    boolean weighted, boolean interior, int light, int overlay) {
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        float rim = woofer.coneOuterZ();
        float face = rim - PASSIVE_FACE_RISE;
        WooferRenderer.emitRoundSurround(pose, c, woofer, 0f, 1f, PASSIVE_SURROUND_RGB, weighted, light, overlay);
        float[] radii = {WooferKinematics.CONE_OUTER_RADIUS, PASSIVE_BEVEL_RADIUS, 0f};
        float[] depths = {rim, face, face};
        int[] colors = {PASSIVE_BEVEL_RGB, PASSIVE_FACE_RGB, PASSIVE_FACE_RGB};
        int[] overlays = {rigid, rigid, rigid};
        float[] slopes = {0.25f, 0f, 0f};
        Mesh.emitRevolvedSurface(pose, c, radii, depths, slopes, 0f, 1f, 28, PASSIVE_FACE_RGB, colors, light,
                overlays);
        if (!interior) return;
        WooferRenderer.emitRoundSurround(pose, c, woofer, WooferKinematics.DIAPHRAGM_THICKNESS, -1f, 0x1A1D21,
                weighted, light, overlay);
        float back = rim + PASSIVE_PLATE_THICKNESS;
        Mesh.emitOffsetDisc(pose, c, 0f, 0f, WooferKinematics.CONE_OUTER_RADIUS, back, 0x1A1D21, 1f, light, rigid);
        WooferRenderer.renderSpider(pose, c, woofer, weighted, light, overlay);
        float spider = woofer.spiderInnerZ();
        Mesh.emitCylinderShell(pose, c, WooferKinematics.FORMER_RADIUS, back, spider + PASSIVE_STEM_PAST,
                MASS_STEEL_RGB, light, rigid);
        float m0 = spider + PASSIVE_MASS_GAP, m1 = m0 + PASSIVE_BRASS_LENGTH, m2 = m1 + PASSIVE_STEEL_LENGTH;
        Mesh.emitOffsetCylinderShell(pose, c, 0f, 0f, PASSIVE_BRASS_RADIUS, m0, m1, POST_BRASS_RGB, light, rigid);
        Mesh.emitOffsetDisc(pose, c, 0f, 0f, PASSIVE_BRASS_RADIUS, m0, POST_BRASS_RGB, -1f, light, rigid);
        Mesh.emitOffsetDisc(pose, c, 0f, 0f, PASSIVE_BRASS_RADIUS, m1, POST_BRASS_RGB, 1f, light, rigid);
        Mesh.emitOffsetCylinderShell(pose, c, 0f, 0f, PASSIVE_STEEL_RADIUS, m1, m2, MASS_STEEL_RGB, light, rigid);
        Mesh.emitOffsetDisc(pose, c, 0f, 0f, PASSIVE_STEEL_RADIUS, m2, MASS_STEEL_RGB, 1f, light, rigid);
        Mesh.emitOffsetCylinderShell(pose, c, 0f, 0f, PASSIVE_STUD_RADIUS, m2, m2 + PASSIVE_STUD_LENGTH,
                0xB8C0C8, light, rigid);
        Mesh.emitOffsetDisc(pose, c, 0f, 0f, PASSIVE_STUD_RADIUS, m2 + PASSIVE_STUD_LENGTH, 0xD4DCE4, 1f, light,
                rigid);
    }
}
