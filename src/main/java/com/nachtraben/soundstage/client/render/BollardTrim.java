package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.WooferKinematics;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import net.minecraft.util.Mth;

final class BollardTrim implements CabinetTrim {
    static final BollardTrim INSTANCE = new BollardTrim();

    private BollardTrim() {}

    static void renderGardenBollardStatic(SpeakerFinish finish, boolean grille, GeometrySink sink,
                                                  int light, int overlay) {
        boolean clear = finish.isTransparent();
        if (!clear) {
            CabinetRenderer.renderWoodBox(finish, 4.8f, 1.6f, 4.8f, 11.2f, 9.5f, 11.2f, sink, light, overlay);
        }

        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            Mesh.emitBoxUnits(pose, c, 3.9f, 0.0f, 3.9f, 12.1f, 0.85f, 12.1f, 0x1A1D21, light, overlay);
            Mesh.emitBoxUnits(pose, c, 4.35f, 0.85f, 4.35f, 11.65f, 1.60f, 11.65f, 0x262A30, light, overlay);
            for (float bx : new float[]{4.10f, 11.45f}) {
                for (float bz : new float[]{4.10f, 11.45f}) {
                    Mesh.emitBoxUnits(pose, c, bx, 0.85f, bz, bx + 0.45f, 1.08f, bz + 0.45f,
                            0x7A838E, light, overlay);
                }
            }

            if (clear) {
                CabinetRenderer.clearBoxEdges(pose, c, 4.8f, 1.6f, 4.8f, 11.2f, 9.5f, 11.2f,
                        0.45f, light, overlay);
                Mesh.emitBoxUnits(pose, c, 5.4f, 6.2f, 5.4f, 10.6f, 6.45f, 10.6f, 0x22262C, light, overlay);
                Mesh.emitBoxUnits(pose, c, 6.4f, 6.8f, 6.4f, 9.6f, 9.2f, 9.6f, 0x262A30, light, overlay);
                Mesh.emitBoxUnits(pose, c, 6.2f, 2.3f, 6.2f, 9.8f, 2.55f, 9.8f, 0x1B462C, light, overlay);
                Mesh.emitBoxUnits(pose, c, 7.2f, 2.55f, 7.2f, 8.8f, 3.55f, 8.8f, 0xC97434, light, overlay);
                Mesh.emitBoxUnits(pose, c, 6.45f, 2.55f, 6.45f, 7.15f, 3.15f, 7.45f, 0xC9A238, light, overlay);
            }

            Mesh.emitBoxUnits(pose, c, 4.75f, 9.40f, 4.75f, 11.25f, 9.62f, 11.25f, 0x202429, light, overlay);
            for (float sx : new float[]{4.70f, 10.78f}) {
                for (float sz : new float[]{4.70f, 10.78f}) {
                    Mesh.emitBoxUnits(pose, c, sx, 9.40f, sz, sx + 0.52f, 13.85f, sz + 0.52f,
                            0x2C3138, light, overlay);
                }
            }

            emitConicalReflectorY(pose, c, 8.0f, 8.0f, 2.55f, 2.15f, 9.62f, 10.22f,
                    0x555E69, 0x555E69, false, light, overlay);
            emitConicalReflectorY(pose, c, 8.0f, 8.0f, 2.15f, 1.15f, 10.22f, 11.15f,
                    0x87909B, 0x87909B, false, light, overlay);
            emitConicalReflectorY(pose, c, 8.0f, 8.0f, 1.15f, 0.14f, 11.15f, 12.15f,
                    0xBDC6D0, 0xD4DCE4, true, light, overlay);

            Mesh.emitBoxUnits(pose, c, 3.9f, 13.80f, 3.9f, 12.1f, 14.65f, 12.1f, 0x1E2126, light, overlay);
            Mesh.emitBoxUnits(pose, c, 4.15f, 14.65f, 4.15f, 11.85f, 15.45f, 11.85f, 0x272B32, light, overlay);
            Mesh.emitBoxUnits(pose, c, 4.65f, 15.45f, 4.65f, 11.35f, 16.00f, 11.35f, 0x323740, light, overlay);

            emitHorizontalRingY(pose, c, 8.0f, 8.0f, 2.05f, 2.60f, 13.52f, 13.82f, 0x2A2F36, light, overlay);

            if (grille) {
                int rawGrille = finish.grilleBlock().defaultMapColor().col;
                int slatRgb = rawGrille == 0 ? 0x383D45 : rawGrille;
                int shadowRgb = 0x1E2228;
                for (float yLo : new float[]{10.10f, 11.35f, 12.60f}) {
                    float yHi = yLo + 0.45f;
                    emitBollardLouverRing(pose, c, 4.60f, 11.40f, 0.40f, yLo, yLo + 0.12f, shadowRgb, light, overlay);
                    emitBollardLouverRing(pose, c, 4.60f, 11.40f, 0.40f, yLo + 0.12f, yHi, slatRgb, light, overlay);
                }
            }
        }));
    }

    static void emitBollardLouverRing(PoseStack.Pose pose, VertexConsumer c, float lo, float hi,
                                              float thick, float y0, float y1, int rgb, int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, lo, y0, lo, hi, y1, lo + thick, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, lo, y0, hi - thick, hi, y1, hi, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, lo, y0, lo + thick, lo + thick, y1, hi - thick, rgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, hi - thick, y0, lo + thick, hi, y1, hi - thick, rgb, light, overlay);
    }

    static void emitConicalReflectorY(PoseStack.Pose pose, VertexConsumer c, float cx, float cz,
                                              float rBot, float rTop, float yBot, float yTop,
                                              int botRgb, int topRgb, boolean withCap, int light, int overlay) {
        int segs = 28;
        float dr = rTop - rBot;
        float dy = yTop - yBot;
        float len = Mth.sqrt(dr * dr + dy * dy);
        float nr = dy / len;
        float ny = -dr / len;
        float xC = CabinetRenderer.at(cx), zC = CabinetRenderer.at(cz);
        float rb = rBot / 16f, rt = rTop / 16f;
        float yb = CabinetRenderer.at(yBot), yt = CabinetRenderer.at(yTop);
        boolean upward = yTop >= yBot;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segs);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            float mid = (a0 + a1) * 0.5f;
            float nx = Mth.cos(mid) * (upward ? nr : -nr);
            float nz = Mth.sin(mid) * (upward ? nr : -nr);
            float nyOut = upward ? ny : -ny;
            if (upward) {
                Mesh.emitQuad(pose, c,
                        xC + c0 * rb, yb, zC + s0 * rb,
                        xC + c0 * rt, yt, zC + s0 * rt,
                        xC + c1 * rt, yt, zC + s1 * rt,
                        xC + c1 * rb, yb, zC + s1 * rb,
                        botRgb, 255, nx, nyOut, nz, light, overlay);
            } else {
                Mesh.emitQuad(pose, c,
                        xC + c1 * rb, yb, zC + s1 * rb,
                        xC + c1 * rt, yt, zC + s1 * rt,
                        xC + c0 * rt, yt, zC + s0 * rt,
                        xC + c0 * rb, yb, zC + s0 * rb,
                        botRgb, 255, nx, nyOut, nz, light, overlay);
            }
        }
        if (withCap) {
            float yCap = yt;
            float nyCap = upward ? 1f : -1f;
            for (int i = 0; i < segs; i++) {
                float a0 = (float) (Math.PI * 2.0 * i / segs);
                float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
                float x0 = xC + Mth.cos(a0) * rt, z0 = zC + Mth.sin(a0) * rt;
                float x1 = xC + Mth.cos(a1) * rt, z1 = zC + Mth.sin(a1) * rt;
                if (upward) {
                    Mesh.emitQuad(pose, c, xC, yCap, zC, x1, yCap, z1, x0, yCap, z0, xC, yCap, zC,
                            topRgb, 255, 0f, nyCap, 0f, light, overlay);
                } else {
                    Mesh.emitQuad(pose, c, xC, yCap, zC, x0, yCap, z0, x1, yCap, z1, xC, yCap, zC,
                            topRgb, 255, 0f, nyCap, 0f, light, overlay);
                }
            }
        }
    }

    static void emitHorizontalRingY(PoseStack.Pose pose, VertexConsumer c, float cx, float cz,
                                            float rInner, float rOuter, float yBot, float yTop,
                                            int rgb, int light, int overlay) {
        int segs = 24;
        float xC = CabinetRenderer.at(cx), zC = CabinetRenderer.at(cz);
        float ri = rInner / 16f, ro = rOuter / 16f;
        float yb = CabinetRenderer.at(yBot), yt = CabinetRenderer.at(yTop);
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segs);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            float mid = (a0 + a1) * 0.5f;
            float nx = Mth.cos(mid), nz = Mth.sin(mid);
            Mesh.emitQuad(pose, c,
                    xC + c0 * ro, yb, zC + s0 * ro,
                    xC + c0 * ro, yt, zC + s0 * ro,
                    xC + c1 * ro, yt, zC + s1 * ro,
                    xC + c1 * ro, yb, zC + s1 * ro,
                    rgb, 255, nx, 0f, nz, light, overlay);
            Mesh.emitQuad(pose, c,
                    xC + c1 * ri, yb, zC + s1 * ri,
                    xC + c0 * ri, yb, zC + s0 * ri,
                    xC + c0 * ro, yb, zC + s0 * ro,
                    xC + c1 * ro, yb, zC + s1 * ro,
                    rgb, 255, 0f, -1f, 0f, light, overlay);
        }
    }

    private static final float DRIVER_UNIT_PX = 1.6f / WooferKinematics.SPIDER_SPAN;
    private static final float DRIVER_RIM_PX = 2.05f;
    private static final float CONE_EDGE_PX = 1.8f;

    static void renderBollardDriverDynamic(float excursion, PoseStack poseStack, GeometrySink sink,
                                           int light, int overlay) {
        poseStack.pushPose();
        poseStack.translate(CabinetRenderer.at(8.0f), CabinetRenderer.at(13.54f), CabinetRenderer.at(8.0f));
        poseStack.mulPose(Axis.XP.rotationDegrees(-90f));
        float scale = DRIVER_UNIT_PX / 16f;
        poseStack.scale(scale, scale, scale);
        WooferRenderer.renderMovingPart(WooferRenderer.Part.BOLLARD_DRIVER, false, excursion, poseStack, sink, light,
                overlay);
        poseStack.popPose();
    }

    // The cone moves whole as a piston; only the surround between its edge and the rim bends.
    static void emitDriver(PoseStack.Pose pose, VertexConsumer c, WooferKinematics.Pose woofer,
                           boolean weighted, boolean interior, int light, int overlay) {
        float rim = DRIVER_RIM_PX / DRIVER_UNIT_PX;
        float edge = CONE_EDGE_PX / DRIVER_UNIT_PX;
        float throat = 0.45f / DRIVER_UNIT_PX;
        float throatRestZ = -0.28f / DRIVER_UNIT_PX;
        float coneSlope = -throatRestZ / (rim - throat);
        float edgeRestZ = throatRestZ * (rim - edge) / (rim - throat);
        float moved = weighted ? 0f : woofer.displacement();
        float edgeZ = edgeRestZ + moved;
        float throatZ = throatRestZ + moved;
        float surroundSlope = edgeZ / (edge - rim);
        int fixed = weighted ? Mesh.weightOverlay(0f) | WooferKinematics.SPIDER_CODE << 16 : overlay;
        int carried = weighted ? Mesh.weightOverlay(1f) | WooferKinematics.SPIDER_CODE << 16 : overlay;
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        Mesh.emitRevolvedSurface(pose, c, new float[]{rim, edge}, new float[]{0f, edgeZ},
                new float[]{surroundSlope, surroundSlope}, 0f, 1f, 28, 0x181A1D, light, new int[]{fixed, carried});
        Mesh.emitRevolvedSurface(pose, c, new float[]{edge, throat}, new float[]{edgeZ, throatZ},
                new float[]{coneSlope, coneSlope}, 0f, 1f, 28, 0x181A1D, light, new int[]{rigid, rigid});
        Mesh.emitRevolvedSurface(pose, c, new float[]{throat, 0f}, new float[]{throatZ, throatZ},
                new float[]{0f, 0f}, 0f, 1f, 28, 0x2D323A, light, new int[]{rigid, rigid});
    }

    @Override
    public float ownConePx() {
        return 2f * DRIVER_RIM_PX * WooferKinematics.FLANGE_OUTER_HALF / WooferKinematics.SURROUND_OUTER_HALF;
    }

    @Override
    public float ownUnitPx() {
        return DRIVER_UNIT_PX;
    }

    private static final CabinetRenderer.ClearShell LANTERN =
            new CabinetRenderer.BoxShell(4.8f, 1.6f, 4.8f, 11.2f, 9.5f, 11.2f, 0.45f, true, false);

    @Override
    public void renderStatic(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                             boolean showBumper, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        renderGardenBollardStatic(finish, grille, sink, light, overlay);
    }

    @Override
    public boolean movesOwnParts() {
        return true;
    }

    @Override
    public void renderMovingParts(float excursion, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        renderBollardDriverDynamic(excursion, poseStack, sink, light, overlay);
    }

    // A glass finish shows the lantern box, not the whole post.
    @Override
    public CabinetRenderer.ClearShell clearShell(CabinetDesign design) {
        return LANTERN;
    }
}
