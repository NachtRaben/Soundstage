package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import net.minecraft.util.Mth;

// The venue cabinets' trims: the PA top's pole cup and rigging, the cardioid sub's guards and skids, and the folded
// horn sub's guards and the fold inside its mouth; and the drivers a cabinet holds behind its front.
final class VenueCabinetTrim {
    private VenueCabinetTrim() {}

    static final CabinetRenderer.SideRectCutout[] PA_TOP_15_HANDLES = {
            new CabinetRenderer.SideRectCutout(7.6f, 9.0f, 1.15f, 1.05f)};
    static final CabinetRenderer.SideRectCutout[] CARDIOID_SUB_HANDLES = {
            new CabinetRenderer.SideRectCutout(8.0f, 5.2f, 1.40f, 1.10f),
            new CabinetRenderer.SideRectCutout(8.0f, 11.4f, 1.40f, 1.10f)};
    static final CabinetRenderer.SideRectCutout[] HORN_SUB_HANDLES = {
            new CabinetRenderer.SideRectCutout(24.0f, 12.2f, 1.55f, 1.65f),
            new CabinetRenderer.SideRectCutout(14.6f, 8.6f, 1.55f, 1.65f)};

    static final CabinetTrim PA_TOP = new CabinetTrim() {
        @Override
        public CabinetRenderer.SideRectCutout[] sideHandles() {
            return PA_TOP_15_HANDLES;
        }

        @Override
        public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                              boolean showBumper, GeometrySink sink, int light, int overlay) {
            boolean clear = finish.isTransparent();
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                    renderPaTopTrim(design.layout(), clear, pose, c, light, overlay)));
        }
    };

    static final CabinetTrim CARDIOID_SUB = new CabinetTrim() {
        @Override
        public CabinetRenderer.SideRectCutout[] sideHandles() {
            return CARDIOID_SUB_HANDLES;
        }

        @Override
        public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                              boolean showBumper, GeometrySink sink, int light, int overlay) {
            boolean clear = finish.isTransparent();
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                    renderCardioidSubTrim(design.layout(), clear, pose, c, light, overlay)));
        }
    };

    static final CabinetTrim HORN_SUB = new CabinetTrim() {
        @Override
        public CabinetRenderer.SideRectCutout[] sideHandles() {
            return HORN_SUB_HANDLES;
        }

        @Override
        public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                              boolean showBumper, GeometrySink sink, int light, int overlay) {
            boolean clear = finish.isTransparent();
            boolean inside = clear || !grille;
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                    renderHornSubTrim(design.layout(), design.throatDriver(), clear, inside, pose, c, light,
                            overlay)));
        }

        // The panel under the mouth is glass too, so the driver's chamber shows from the front.
        @Override
        public CabinetRenderer.ClearShell clearShell(CabinetDesign design) {
            return design == CabinetDesign.HORN_SUBWOOFER_GLASS_DESIGN ? HORN_GLASS_SHELL : HORN_SHELL;
        }
    };

    private static final CabinetRenderer.ClearShell HORN_SHELL = (pose, c, rgb, alpha, light, overlay) ->
            hornShell(CabinetDesign.HORN_SUBWOOFER_DESIGN, pose, c, rgb, alpha, light, overlay);
    private static final CabinetRenderer.ClearShell HORN_GLASS_SHELL = (pose, c, rgb, alpha, light, overlay) ->
            hornShell(CabinetDesign.HORN_SUBWOOFER_GLASS_DESIGN, pose, c, rgb, alpha, light, overlay);

    private static void hornShell(CabinetDesign design, PoseStack.Pose pose, VertexConsumer c, int rgb, int alpha,
                                  int light, int overlay) {
        design.panes(pose, c, rgb, alpha, light, overlay);
        CabinetRenderer.frontWindowPane(pose, c, design.layout(), CabinetDesign.HORN_MOUTH_BOTTOM_PX, rgb, alpha,
                light, overlay);
    }

    private static final int CORNER_GUARD_RGB = 0x16181B;
    private static final int POLE_CUP_RGB = 0x262930;
    private static final int POLE_BORE_RGB = 0x0B0C0E;
    private static final int RIG_BOSS_RGB = 0x383D46;
    private static final int RIG_BOLT_RGB = 0x626A75;
    private static final int SKID_RGB = 0x141619;
    private static final int SKID_RAIL_RGB = 0x2D3138;
    private static final int THROAT_BACK_RGB = 0x151618;
    private static final int HOLE_SEGMENTS = 32;

    private static void renderPaTopTrim(CabinetRenderer.Layout l, boolean clear, PoseStack.Pose pose, VertexConsumer c,
                                int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, 6.4f, 0.0f, 6.7f, 9.6f, l.y0(), 9.9f, POLE_CUP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, 6.1f, l.y0() - 0.18f, 6.4f, 9.9f, l.y0() + 0.02f, 10.2f,
                CORNER_GUARD_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, 7.05f, 0.0f, 7.35f, 8.95f, 0.06f, 9.25f, POLE_BORE_RGB, light, overlay);

        for (float rx : new float[]{l.x0() + 1.4f, l.x1() - 1.4f}) {
            Mesh.emitBoxUnits(pose, c, rx - 0.45f, l.y1() - 0.12f, l.z0() + 3.0f,
                    rx + 0.45f, l.y1() + 0.08f, l.z0() + 3.9f, RIG_BOSS_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, rx - 0.22f, l.y1(), l.z0() + 3.23f,
                    rx + 0.22f, l.y1() + 0.16f, l.z0() + 3.67f, RIG_BOLT_RGB, light, overlay);
        }

        renderSideHandles(l, PA_TOP_15_HANDLES, clear, pose, c, light, overlay);
    }

    private static void renderCardioidSubTrim(CabinetRenderer.Layout l, boolean clear, PoseStack.Pose pose,
            VertexConsumer c,
                                      int light, int overlay) {
        emitEightCornerGuards(l, pose, c, light, overlay);

        // The skids straddle the top and bottom, so no face lies on the casing or its glass; a stacked box's
        // bottom runner sits between the rails of the one below.
        for (float sx : new float[]{l.x0() + 2.6f, l.x1() - 4.4f}) {
            Mesh.emitBoxUnits(pose, c, sx + 0.34f, l.y0() - 0.12f, l.z0() + 1.4f,
                    sx + 1.46f, l.y0() + 0.16f, l.z1() - 1.4f, SKID_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, sx, l.y1() - 0.16f, l.z0() + 1.4f,
                    sx + 0.28f, l.y1() + 0.12f, l.z1() - 1.4f, SKID_RAIL_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, sx + 1.52f, l.y1() - 0.16f, l.z0() + 1.4f,
                    sx + 1.8f, l.y1() + 0.12f, l.z1() - 1.4f, SKID_RAIL_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, sx + 0.28f, l.y1() - 0.26f, l.z0() + 1.4f,
                    sx + 1.52f, l.y1() - 0.14f, l.z1() - 1.4f, SKID_RGB, light, overlay);
        }

        renderSideHandles(l, CARDIOID_SUB_HANDLES, clear, pose, c, light, overlay);
    }

    // The fold board runs from the mouth's lower edge up to here, where the path turns down behind it.
    private static final float FOLD_BACK_Z = 10.6f;
    private static final float FOLD_BACK_Y = 23.0f;
    private static final float FOLD_THICKNESS = 0.7f;
    private static final float HORN_BACK_Z = 14.9f;
    private static final float GLASS_GAP = 0.3f;
    private static final int FOLD_BOARD_RGB = 0x6E737B;
    private static final int FOLD_LIP_RGB = 0x8E949D;
    private static final int HORN_LINER_RGB = 0x17181B;
    private static final int PARTITION_RGB = 0x2E3237;

    private static void renderHornSubTrim(CabinetRenderer.Layout l, CabinetDesign.RecessedDriver inner, boolean clear,
                                  boolean inside, PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        emitEightCornerGuards(l, pose, c, light, overlay);
        renderSideHandles(l, HORN_SUB_HANDLES, clear, pose, c, light, overlay);
        if (!inside) return;

        float bz = l.baffleZ(), front = bz + CabinetRenderer.BAFFLE_THICKNESS;
        float floor = l.y0() + l.frame(), top = l.y1() - l.frame();
        float wallL = l.x0() + l.frame(), wallR = l.x1() - l.frame();
        // Opaque, the path is lined to the walls; glass-cased, its boards reach almost to the panes.
        float x0 = clear ? l.x0() + GLASS_GAP : wallL, x1 = clear ? l.x1() - GLASS_GAP : wallR;
        float mouth = CabinetDesign.HORN_MOUTH_BOTTOM_PX;
        float slope = (FOLD_BACK_Y - mouth) / (FOLD_BACK_Z - front);

        Mesh.emitBoxUnits(pose, c, wallL + 0.05f, mouth - 0.40f, bz - 0.12f, wallR - 0.05f, mouth + 0.30f,
                front + 0.5f, FOLD_LIP_RGB, light, overlay);
        foldBoard(pose, c, x0, x1, front, mouth, FOLD_BACK_Z, FOLD_BACK_Y, clear, light, overlay);
        // The edge stops short of the board's ends, so its sides never lie on a lining or on the board's own sides.
        Mesh.emitBoxUnits(pose, c, x0 + 0.1f, FOLD_BACK_Y - 0.35f, FOLD_BACK_Z - 0.5f, x1 - 0.1f, FOLD_BACK_Y + 0.25f,
                FOLD_BACK_Z + 0.1f, FOLD_LIP_RGB, light, overlay);

        if (!clear) {
            quadY(pose, c, top, x0, x1, bz, HORN_BACK_Z, -1f, HORN_LINER_RGB, light, overlay);
            quadX(pose, c, x0, floor, top, bz, HORN_BACK_Z, 1f, HORN_LINER_RGB, light, overlay);
            quadX(pose, c, x1, floor, top, bz, HORN_BACK_Z, -1f, HORN_LINER_RGB, light, overlay);
            quadZ(pose, c, HORN_BACK_Z, x0, x1, floor, top, -1f, HORN_LINER_RGB, light, overlay);
            // A reflector across the top back corner, where the path bends down.
            float r = Mth.sqrt(0.5f);
            quad(pose, c, x0, top, HORN_BACK_Z - 2.3f, x1, top, HORN_BACK_Z - 2.3f, x1, top - 2.3f, HORN_BACK_Z,
                    x0, top - 2.3f, HORN_BACK_Z, FOLD_BOARD_RGB, 0f, -r, -r, light, overlay);
        } else if (inner != null) {
            float t = CabinetRenderer.BAFFLE_THICKNESS;
            float zFront = inner.facesBack() ? inner.z() - t : inner.z(), zBack = zFront + t;
            float boardUnder = mouth + (zBack - front) * slope - FOLD_THICKNESS;
            emitPartition(inner.driver(), CabinetDesign.HORN_PARTITION_BOTTOM_PX, boardUnder, x0, x1, zFront, zBack,
                    pose, c, light, overlay);
        }
    }

    // The fold board, its top rising from the mouth to the back; its sides show only through glass.
    private static void foldBoard(PoseStack.Pose pose, VertexConsumer c, float x0, float x1, float zA, float yA,
                                  float zB, float yB, boolean sides, int light, int overlay) {
        float dz = zB - zA, dy = yB - yA, len = Mth.sqrt(dz * dz + dy * dy);
        float ny = dz / len, nz = -dy / len;
        float t = FOLD_THICKNESS;
        quad(pose, c, x0, yA, zA, x1, yA, zA, x1, yB, zB, x0, yB, zB, FOLD_BOARD_RGB, 0f, ny, nz, light, overlay);
        quad(pose, c, x0, yA - t, zA, x0, yB - t, zB, x1, yB - t, zB, x1, yA - t, zA, FOLD_BOARD_RGB, 0f, -ny, -nz,
                light, overlay);
        quad(pose, c, x0, yB - t, zB, x0, yB, zB, x1, yB, zB, x1, yB - t, zB, FOLD_BOARD_RGB, 0f, 0f, 1f,
                light, overlay);
        if (!sides) return;
        quad(pose, c, x0, yA - t, zA, x0, yA, zA, x0, yB, zB, x0, yB - t, zB, FOLD_BOARD_RGB, -1f, 0f, 0f,
                light, overlay);
        quad(pose, c, x1, yB - t, zB, x1, yB, zB, x1, yA, zA, x1, yA - t, zA, FOLD_BOARD_RGB, 1f, 0f, 0f,
                light, overlay);
    }

    private static void quadX(PoseStack.Pose pose, VertexConsumer c, float x, float y0, float y1, float z0, float z1,
                              float nx, int rgb, int light, int overlay) {
        quad(pose, c, x, y0, z0, x, y1, z0, x, y1, z1, x, y0, z1, rgb, nx, 0f, 0f, light, overlay);
    }

    private static void quadY(PoseStack.Pose pose, VertexConsumer c, float y, float x0, float x1, float z0, float z1,
                              float ny, int rgb, int light, int overlay) {
        quad(pose, c, x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, rgb, 0f, ny, 0f, light, overlay);
    }

    private static void quadZ(PoseStack.Pose pose, VertexConsumer c, float z, float x0, float x1, float y0, float y1,
                              float nz, int rgb, int light, int overlay) {
        quad(pose, c, x0, y0, z, x0, y1, z, x1, y1, z, x1, y0, z, rgb, 0f, 0f, nz, light, overlay);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer c, float ax, float ay, float az, float bx, float by,
                             float bz, float cx, float cy, float cz, float dx, float dy, float dz, int rgb,
                             float nx, float ny, float nz, int light, int overlay) {
        Mesh.emitQuad(pose, c, CabinetRenderer.at(ax), CabinetRenderer.at(ay), CabinetRenderer.at(az),
                CabinetRenderer.at(bx), CabinetRenderer.at(by), CabinetRenderer.at(bz),
                CabinetRenderer.at(cx), CabinetRenderer.at(cy), CabinetRenderer.at(cz),
                CabinetRenderer.at(dx), CabinetRenderer.at(dy), CabinetRenderer.at(dz), rgb, 255, nx, ny, nz,
                light, overlay);
    }

    static void renderRearDriverStatic(CabinetDesign design, boolean interior, PoseStack poseStack,
                                       GeometrySink sink, int light, int overlay) {
        DriverRenderer.Driver rear = design.rearDriver();
        if (rear == null) return;
        WooferRenderer.renderRearStatic(rear.wooferStyle(), rear.size(), rear.x(), rear.y(),
                design.layout().z1(), interior, poseStack, sink, light, overlay);
    }

    static void renderRearDriverDynamic(CabinetDesign design, float excursion, boolean interior,
                                        PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        DriverRenderer.Driver rear = design.rearDriver();
        if (rear == null) return;
        WooferRenderer.renderRearDynamic(rear.wooferStyle(), excursion, rear.size(),
                rear.x(), rear.y(), design.layout().z1(), interior, poseStack, sink, light, overlay);
    }

    static void renderThroatDriverStatic(CabinetDesign design, boolean interior, PoseStack poseStack,
                                         GeometrySink sink, int light, int overlay) {
        CabinetDesign.RecessedDriver throat = design.throatDriver();
        // An inner driver is seen only through a see-through casing.
        if (throat == null || !interior) return;
        DriverRenderer.Driver d = throat.driver();
        if (throat.facesBack()) {
            WooferRenderer.renderRearStatic(d.wooferStyle(), d.size(), d.x(), d.y(), throat.z(),
                    true, poseStack, sink, light, overlay);
        } else {
            WooferRenderer.renderFrontStatic(d.wooferStyle(), d.size(), d.x(), d.y(), throat.z(),
                    true, poseStack, sink, light, overlay);
        }
    }

    static void renderThroatDriverDynamic(CabinetDesign design, float excursion, boolean interior,
                                          PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        CabinetDesign.RecessedDriver throat = design.throatDriver();
        if (throat == null || !interior) return;
        DriverRenderer.Driver d = throat.driver();
        if (throat.facesBack()) {
            WooferRenderer.renderRearDynamic(d.wooferStyle(), excursion, d.size(), d.x(), d.y(), throat.z(),
                    true, poseStack, sink, light, overlay);
        } else {
            WooferRenderer.renderFrontDynamic(d.wooferStyle(), excursion, d.size(), d.x(), d.y(), throat.z(),
                    true, poseStack, sink, light, overlay);
        }
    }

    private static void emitEightCornerGuards(CabinetRenderer.Layout l, PoseStack.Pose pose, VertexConsumer c,
                                              int light, int overlay) {
        float g = 1.24f;
        float[] xs = {l.x0() - 0.04f, l.x1() - g + 0.04f};
        float[] ys = {l.y0() - 0.04f, l.y1() - g + 0.04f};
        float[] zs = {l.z0() - 0.04f, l.z1() - g + 0.04f};
        for (float cx : xs) {
            for (float cy : ys) {
                for (float cz : zs) {
                    Mesh.emitBoxUnits(pose, c, cx, cy, cz, cx + g, cy + g, cz + g, CORNER_GUARD_RGB, light, overlay);
                }
            }
        }
    }

    private static void renderSideHandles(CabinetRenderer.Layout l, CabinetRenderer.SideRectCutout[] handles,
                                          boolean clear, PoseStack.Pose pose, VertexConsumer c,
                                          int light, int overlay) {
        for (CabinetRenderer.SideRectCutout h : handles) {
            CabinetRenderer.renderRecessedHandle(l.x0(), false, h.cy(), h.cz(), h.halfH(), h.halfZ(),
                    clear, pose, c, light, overlay);
            CabinetRenderer.renderRecessedHandle(l.x1(), true, h.cy(), h.cz(), h.halfH(), h.halfZ(),
                    clear, pose, c, light, overlay);
        }
    }

    // The board an inner driver is mounted on, with its cut-out, so the driver never floats inside a clear casing.
    private static void emitPartition(DriverRenderer.Driver d, float y0, float y1, float x0, float x1,
                                      float zFrontPx, float zBackPx, PoseStack.Pose pose, VertexConsumer c,
                                      int light, int overlay) {
        float r = WooferRenderer.openingHalfUnits(d.size());
        float hx0 = Mth.clamp(d.x() - r, x0, x1), hx1 = Mth.clamp(d.x() + r, x0, x1);
        float hy0 = Mth.clamp(d.y() - r, y0, y1), hy1 = Mth.clamp(d.y() + r, y0, y1);
        float zFront = CabinetRenderer.at(zFrontPx);
        float zBack = CabinetRenderer.at(zBackPx);

        emitBaffleRect(pose, c, x0, y0, x1, hy0, zFront, zBack, true, light, overlay);
        emitBaffleRect(pose, c, x0, hy1, x1, y1, zFront, zBack, true, light, overlay);
        emitBaffleRect(pose, c, x0, hy0, hx0, hy1, zFront, zBack, true, light, overlay);
        emitBaffleRect(pose, c, hx1, hy0, x1, hy1, zFront, zBack, true, light, overlay);

        for (int s = 0; s < HOLE_SEGMENTS; s++) {
            float a0 = (float) (Math.PI * 2.0 * s / HOLE_SEGMENTS);
            float a1 = (float) (Math.PI * 2.0 * (s + 1) / HOLE_SEGMENTS);
            float i0x = Mth.cos(a0) * r, i0y = Mth.sin(a0) * r;
            float i1x = Mth.cos(a1) * r, i1y = Mth.sin(a1) * r;
            float m0 = Math.max(Math.abs(i0x), Math.abs(i0y));
            float m1 = Math.max(Math.abs(i1x), Math.abs(i1y));
            float o0x = i0x / m0 * r, o0y = i0y / m0 * r;
            float o1x = i1x / m1 * r, o1y = i1y / m1 * r;
            Mesh.emitQuad(pose, c,
                    CabinetRenderer.at(d.x() + i1x), CabinetRenderer.at(d.y() + i1y), zFront,
                    CabinetRenderer.at(d.x() + o1x), CabinetRenderer.at(d.y() + o1y), zFront,
                    CabinetRenderer.at(d.x() + o0x), CabinetRenderer.at(d.y() + o0y), zFront,
                    CabinetRenderer.at(d.x() + i0x), CabinetRenderer.at(d.y() + i0y), zFront,
                    PARTITION_RGB, 255, 0, 0, -1, light, overlay);
            Mesh.emitQuad(pose, c,
                    CabinetRenderer.at(d.x() + i0x), CabinetRenderer.at(d.y() + i0y), zBack,
                    CabinetRenderer.at(d.x() + o0x), CabinetRenderer.at(d.y() + o0y), zBack,
                    CabinetRenderer.at(d.x() + o1x), CabinetRenderer.at(d.y() + o1y), zBack,
                    CabinetRenderer.at(d.x() + i1x), CabinetRenderer.at(d.y() + i1y), zBack,
                    THROAT_BACK_RGB, 255, 0, 0, 1, light, overlay);
        }
    }

    private static void emitBaffleRect(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float x1, float y1,
                                       float zFront, float zBack, boolean backFace, int light, int overlay) {
        if (x1 <= x0 || y1 <= y0) return;
        float ax0 = CabinetRenderer.at(x0), ax1 = CabinetRenderer.at(x1);
        float ay0 = CabinetRenderer.at(y0), ay1 = CabinetRenderer.at(y1);
        Mesh.emitQuad(pose, c, ax0, ay0, zFront, ax0, ay1, zFront, ax1, ay1, zFront, ax1, ay0, zFront,
                PARTITION_RGB, 255, 0, 0, -1, light, overlay);
        if (backFace) {
            Mesh.emitQuad(pose, c, ax1, ay0, zBack, ax1, ay1, zBack, ax0, ay1, zBack, ax0, ay0, zBack,
                    THROAT_BACK_RGB, 255, 0, 0, 1, light, overlay);
        }
    }
}
