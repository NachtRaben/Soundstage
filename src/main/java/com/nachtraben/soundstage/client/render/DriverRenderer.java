package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.nachtraben.soundstage.client.render.CabinetRenderer.at;

final class DriverRenderer {
    private DriverRenderer() {}

    enum Kind {
        WOOFER, MID_WOOFER, PHASE_PLUG_MID, STUDIO_MID, TWEETER, HORN_TWEETER, PORT_SLOT, SHELF_PORT,
        COAXIAL, VERTICAL_WAVEGUIDE, PAPER_WOOFER, MOUTH, MIDRANGE
    }

    record Driver(Kind kind, float x, float y, float size, float height, float depth) {
        Driver(Kind kind, float x, float y, float size) {
            this(kind, x, y, size, size, 0f);
        }

        Driver(Kind kind, float x, float y, float size, float height) {
            this(kind, x, y, size, height, 0f);
        }

        boolean isMoving() {
            return kind == Kind.WOOFER || kind == Kind.MID_WOOFER
                    || kind == Kind.PHASE_PLUG_MID || kind == Kind.STUDIO_MID
                    || kind == Kind.COAXIAL || kind == Kind.PAPER_WOOFER;
        }

        // A cone drawn whole in the cabinet's bake, at rest.
        boolean isStillCone() {
            return kind == Kind.MIDRANGE;
        }

        boolean isStaticFace() {
            return kind == Kind.TWEETER || kind == Kind.HORN_TWEETER
                    || kind == Kind.PORT_SLOT || kind == Kind.SHELF_PORT
                    || kind == Kind.COAXIAL || kind == Kind.VERTICAL_WAVEGUIDE;
        }

        WooferRenderer.Style wooferStyle() {
            return switch (kind) {
                case WOOFER -> WooferRenderer.Style.SQUARE_SUB;
                case PHASE_PLUG_MID, MIDRANGE -> WooferRenderer.Style.ROUND_PHASE_PLUG;
                case STUDIO_MID -> WooferRenderer.Style.ROUND_STUDIO;
                case PAPER_WOOFER -> WooferRenderer.Style.PAPER;
                default -> WooferRenderer.Style.ROUND_MID;
            };
        }

        CabinetRenderer.Hole hole() {
            return switch (kind) {
                case WOOFER -> CabinetRenderer.Hole.roundedSquare(x, y, size / 2f,
                        WooferRenderer.openingHalfUnits(size));
                case MID_WOOFER, PHASE_PLUG_MID, STUDIO_MID, COAXIAL, PAPER_WOOFER, MIDRANGE ->
                        CabinetRenderer.Hole.circle(x, y, size / 2f, WooferRenderer.openingHalfUnits(size));
                case HORN_TWEETER, PORT_SLOT, SHELF_PORT, VERTICAL_WAVEGUIDE, MOUTH ->
                        CabinetRenderer.Hole.rect(x, y, size / 2f, height / 2f);
                case TWEETER -> CabinetRenderer.Hole.circle(x, y, size, size * 0.62f);
            };
        }
    }

    private static final int TRIM_WALL_RGB = 0x232427;
    private static final int FACEPLATE_RGB = 0x2A2C2F;
    private static final int WAVEGUIDE_OUTER_RGB = 0x36393D;
    private static final int WAVEGUIDE_INNER_RGB = 0x202225;
    private static final int DOME_RING_RGB = 0x0E0F10;
    private static final int DOME_EDGE_RGB = 0xB9BDC3;
    private static final int DOME_CROWN_RGB = 0xE4E7EB;
    private static final int MOTOR_CUP_RGB = 0x2A2E33;
    private static final int MOTOR_CAP_RGB = 0x3A4047;
    private static final int HORN_FLANGE_RGB = 0x2F3237;
    private static final int HORN_WALL_RGB = 0x23262B;
    private static final int HORN_THROAT_RGB = 0x0A0B0D;
    private static final int HORN_BAR_RGB = 0x484D54;

    private static final float PLATE_PROUD = 0.16f;

    static void tweeter(Driver d, float baffleZ, boolean interior, PoseStack.Pose pose, VertexConsumer c,
                        int light, int overlay) {
        if (d.kind() == Kind.HORN_TWEETER) {
            hornTweeter(d, baffleZ, interior, pose, c, light, overlay);
            return;
        }
        if (d.kind() == Kind.VERTICAL_WAVEGUIDE) {
            verticalWaveguide(d, baffleZ, interior, pose, c, light, overlay);
            return;
        }
        if (d.kind() == Kind.COAXIAL) {
            coaxialTweeterBridge(d, baffleZ, pose, c, light, overlay);
            return;
        }
        if (d.kind() == Kind.PORT_SLOT || d.kind() == Kind.SHELF_PORT) {
            portSlot(d, baffleZ, interior, pose, c, light, overlay);
            return;
        }
        float domeBase = 0.14f * d.size() - 0.02f;
        revolve(pose, c, d, baffleZ,
                new float[]{1.00f, 1.00f, 0.66f},
                new float[]{0f, -PLATE_PROUD, -PLATE_PROUD},
                new int[]{TRIM_WALL_RGB, FACEPLATE_RGB}, false, light, overlay);
        revolve(pose, c, d, baffleZ,
                new float[]{0.66f, 0.50f, 0.46f, 0.40f},
                new float[]{-PLATE_PROUD, domeBase - 0.02f, domeBase, domeBase},
                new int[]{WAVEGUIDE_OUTER_RGB, WAVEGUIDE_INNER_RGB, DOME_RING_RGB}, true, light, overlay);
        revolve(pose, c, d, baffleZ,
                new float[]{0.40f, 0.33f, 0.22f, 0.00f},
                new float[]{domeBase, domeBase - 0.06f * d.size(), domeBase - 0.11f * d.size(),
                        domeBase - 0.13f * d.size()},
                new int[]{DOME_EDGE_RGB, DOME_CROWN_RGB, DOME_CROWN_RGB}, true, light, overlay);
        if (interior) {
            float cupR = d.size() * 0.62f / 16f;
            float cx = at(d.x());
            float cy = at(d.y());
            float frontZ = at(baffleZ + 0.05f);
            float backZ = at(baffleZ + Math.max(0.75f, d.size() * 0.55f));
            Mesh.emitOffsetCylinderShell(pose, c, cx, cy, cupR, frontZ, backZ, MOTOR_CUP_RGB, light, overlay);
            Mesh.emitOffsetDisc(pose, c, cx, cy, cupR, backZ, MOTOR_CAP_RGB, 1f, light, overlay);
        }
    }

    static void hornTweeter(Driver d, float baffleZ, boolean interior, PoseStack.Pose pose, VertexConsumer c,
                            int light, int overlay) {
        float hw = d.size() / 2f;
        float hh = d.height() / 2f;
        float x0 = d.x() - hw, x1 = d.x() + hw;
        float y0 = d.y() - hh, y1 = d.y() + hh;
        float rim = 0.32f;
        float ix0 = x0 + rim, ix1 = x1 - rim;
        float iy0 = y0 + rim, iy1 = y1 - rim;
        float tw = hw * 0.34f, th = hh * 0.34f;
        float tx0 = d.x() - tw, tx1 = d.x() + tw;
        float ty0 = d.y() - th, ty1 = d.y() + th;
        float zFront = baffleZ - PLATE_PROUD;
        float zThroat = baffleZ + 0.68f;

        Mesh.emitBoxUnits(pose, c, x0, y1 - rim, zFront, x1, y1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, y0, zFront, x1, y0 + rim, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, iy0, zFront, ix0, iy1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ix1, iy0, zFront, x1, iy1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);

        float slopeX = zThroat - zFront;
        float dx = ix0 - tx0, dy = iy0 - ty0;
        float lenX = Mth.sqrt(dx * dx + slopeX * slopeX);
        float lenY = Mth.sqrt(dy * dy + slopeX * slopeX);
        float nxSide = slopeX / lenX, nzSide = -dx / lenX;
        float nyVert = slopeX / lenY, nzVert = -dy / lenY;

        emitUnitQuad(pose, c, ix0, iy0, zFront, ix0, iy1, zFront, tx0, ty1, zThroat, tx0, ty0, zThroat,
                HORN_WALL_RGB, nxSide, 0f, nzSide, light, overlay);
        emitUnitQuad(pose, c, tx1, ty0, zThroat, tx1, ty1, zThroat, ix1, iy1, zFront, ix1, iy0, zFront,
                HORN_WALL_RGB, -nxSide, 0f, nzSide, light, overlay);
        emitUnitQuad(pose, c, ix0, iy1, zFront, ix1, iy1, zFront, tx1, ty1, zThroat, tx0, ty1, zThroat,
                HORN_WALL_RGB, 0f, -nyVert, nzVert, light, overlay);
        emitUnitQuad(pose, c, tx0, ty0, zThroat, tx1, ty0, zThroat, ix1, iy0, zFront, ix0, iy0, zFront,
                HORN_WALL_RGB, 0f, nyVert, nzVert, light, overlay);

        emitUnitQuad(pose, c, tx0, ty0, zThroat, tx0, ty1, zThroat, tx1, ty1, zThroat, tx1, ty0, zThroat,
                HORN_THROAT_RGB, 0f, 0f, -1f, light, overlay);
        float barH = th * 0.24f;
        Mesh.emitBoxUnits(pose, c, tx0, d.y() - barH, zThroat - 0.14f, tx1, d.y() + barH, zThroat,
                HORN_BAR_RGB, light, overlay);

        if (interior) {
            emitUnitQuad(pose, c, tx0, ty0, zThroat, tx0, ty1, zThroat, ix0, iy1, baffleZ + 0.02f,
                    ix0, iy0, baffleZ + 0.02f, MOTOR_CUP_RGB, -nxSide, 0f, -nzSide, light, overlay);
            emitUnitQuad(pose, c, ix1, iy0, baffleZ + 0.02f, ix1, iy1, baffleZ + 0.02f, tx1, ty1, zThroat,
                    tx1, ty0, zThroat, MOTOR_CUP_RGB, nxSide, 0f, -nzSide, light, overlay);
            emitUnitQuad(pose, c, tx0, ty1, zThroat, tx1, ty1, zThroat, ix1, iy1, baffleZ + 0.02f,
                    ix0, iy1, baffleZ + 0.02f, MOTOR_CUP_RGB, 0f, nyVert, -nzVert, light, overlay);
            emitUnitQuad(pose, c, ix0, iy0, baffleZ + 0.02f, ix1, iy0, baffleZ + 0.02f, tx1, ty0, zThroat,
                    tx0, ty0, zThroat, MOTOR_CUP_RGB, 0f, -nyVert, -nzVert, light, overlay);
            float driverR = Math.min(hw * 0.42f, hh * 0.85f) / 16f;
            float cx = at(d.x()), cy = at(d.y());
            float frontZ = at(zThroat);
            float backZ = at(zThroat + 0.95f);
            Mesh.emitOffsetCylinderShell(pose, c, cx, cy, driverR, frontZ, backZ, MOTOR_CUP_RGB, light, overlay);
            Mesh.emitOffsetDisc(pose, c, cx, cy, driverR, backZ, MOTOR_CAP_RGB, 1f, light, overlay);
        }
    }

    private static void coaxialTweeterBridge(Driver d, float baffleZ, PoseStack.Pose pose, VertexConsumer c,
                                             int light, int overlay) {
        float outerSpan = d.size() * 0.455f;
        float podR = d.size() * 0.160f;
        float zPodBack = baffleZ - 0.36f;
        float zPodFront = baffleZ - 0.54f;
        float vaneInnerR = podR * 0.82f;
        float vaneHalfW = 0.085f;
        float zVaneFront = baffleZ - 0.62f;
        float zVaneBack = baffleZ - 0.54f;

        for (int i = 0; i < 3; i++) {
            float angle = (float) (Math.PI * 0.5 + i * (Math.PI * 2.0 / 3.0));
            emitRadialSpiderVane(pose, c, d.x(), d.y(), angle, vaneInnerR, outerSpan,
                    vaneHalfW, zVaneFront, zVaneBack, 0x3A4048, light, overlay);
        }

        float cx = at(d.x()), cy = at(d.y());
        Mesh.emitOffsetCylinderShell(pose, c, cx, cy, podR / 16f, at(zPodFront), at(zPodBack),
                0x4A515B, light, overlay);
        Mesh.emitOffsetDisc(pose, c, cx, cy, podR / 16f, at(zPodBack), 0x2F343B, 1f, light, overlay);

        Driver pod = new Driver(Kind.TWEETER, d.x(), d.y(), podR);
        revolve(pose, c, pod, zPodFront,
                new float[]{1.00f, 1.00f, 0.72f},
                new float[]{0f, -0.06f, -0.06f},
                new int[]{0x5C6470, 0x8F98A3}, false, light, overlay);
        revolve(pose, c, pod, zPodFront,
                new float[]{0.72f, 0.56f, 0.48f},
                new float[]{-0.06f, 0.02f, 0.02f},
                new int[]{0x484E57, DOME_RING_RGB}, true, light, overlay);
        revolve(pose, c, pod, zPodFront,
                new float[]{0.48f, 0.36f, 0.22f, 0.00f},
                new float[]{0.02f, -0.03f, -0.07f, -0.09f},
                new int[]{0x7E8793, 0xB4BCC6, 0xDCE2E8}, true, light, overlay);
    }

    private static void emitRadialSpiderVane(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                             float angle, float rIn, float rOut, float halfW,
                                             float zFront, float zBack, int rgb, int light, int overlay) {
        float rx = Mth.cos(angle), ry = Mth.sin(angle);
        float tx = -ry, ty = rx;
        float ix = cx + rx * rIn, iy = cy + ry * rIn;
        float ox = cx + rx * rOut, oy = cy + ry * rOut;
        float oxA = ox + tx * halfW, oyA = oy + ty * halfW;
        float oxB = ox - tx * halfW, oyB = oy - ty * halfW;
        float ixA = ix + tx * halfW, iyA = iy + ty * halfW;
        float ixB = ix - tx * halfW, iyB = iy - ty * halfW;

        emitUnitQuad(pose, c, ixA, iyA, zFront, oxA, oyA, zFront, oxB, oyB, zFront, ixB, iyB, zFront,
                rgb, 0f, 0f, -1f, light, overlay);
        emitUnitQuad(pose, c, ixB, iyB, zBack, oxB, oyB, zBack, oxA, oyA, zBack, ixA, iyA, zBack,
                rgb, 0f, 0f, 1f, light, overlay);
        emitUnitQuad(pose, c, ixA, iyA, zBack, oxA, oyA, zBack, oxA, oyA, zFront, ixA, iyA, zFront,
                rgb, tx, ty, 0f, light, overlay);
        emitUnitQuad(pose, c, ixB, iyB, zFront, oxB, oyB, zFront, oxB, oyB, zBack, ixB, iyB, zBack,
                rgb, -tx, -ty, 0f, light, overlay);
    }

    private static void verticalWaveguide(Driver d, float baffleZ, boolean interior, PoseStack.Pose pose,
                                          VertexConsumer c, int light, int overlay) {
        float hw = d.size() / 2f;
        float hh = d.height() / 2f;
        float x0 = d.x() - hw, x1 = d.x() + hw;
        float y0 = d.y() - hh, y1 = d.y() + hh;
        float rim = 0.24f;
        float ix0 = x0 + rim, ix1 = x1 - rim;
        float iy0 = y0 + rim, iy1 = y1 - rim;
        float tw = hw * 0.44f, th = hh * 0.88f;
        float tx0 = d.x() - tw, tx1 = d.x() + tw;
        float ty0 = d.y() - th, ty1 = d.y() + th;
        float zFront = baffleZ - 0.14f;
        float zThroat = baffleZ + 0.72f;

        Mesh.emitBoxUnits(pose, c, x0, y1 - rim, zFront, x1, y1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, y0, zFront, x1, y0 + rim, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, iy0, zFront, ix0, iy1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ix1, iy0, zFront, x1, iy1, baffleZ + 0.02f, HORN_FLANGE_RGB, light, overlay);

        float slope = zThroat - zFront;
        float dx = tx0 - ix0, dy = ty0 - iy0;
        float lenX = Mth.sqrt(dx * dx + slope * slope);
        float lenY = Mth.sqrt(dy * dy + slope * slope);
        float nxSide = slope / lenX, nzSide = -dx / lenX;
        float nyVert = slope / lenY, nzVert = -dy / lenY;

        emitUnitQuad(pose, c, ix0, iy0, zFront, ix0, iy1, zFront, tx0, ty1, zThroat, tx0, ty0, zThroat,
                HORN_WALL_RGB, nxSide, 0f, nzSide, light, overlay);
        emitUnitQuad(pose, c, tx1, ty0, zThroat, tx1, ty1, zThroat, ix1, iy1, zFront, ix1, iy0, zFront,
                HORN_WALL_RGB, -nxSide, 0f, nzSide, light, overlay);
        emitUnitQuad(pose, c, ix0, iy1, zFront, ix1, iy1, zFront, tx1, ty1, zThroat, tx0, ty1, zThroat,
                HORN_WALL_RGB, 0f, -nyVert, nzVert, light, overlay);
        emitUnitQuad(pose, c, tx0, ty0, zThroat, tx1, ty0, zThroat, ix1, iy0, zFront, ix0, iy0, zFront,
                HORN_WALL_RGB, 0f, nyVert, nzVert, light, overlay);

        emitUnitQuad(pose, c, tx0, ty0, zThroat, tx0, ty1, zThroat, tx1, ty1, zThroat, tx1, ty0, zThroat,
                0x111316, 0f, 0f, -1f, light, overlay);

        int louvers = 5;
        int louverRgb = 0x242830;
        float louverHalfH = 0.10f;
        float lz0 = zFront + 0.16f;
        float lz1 = zThroat - 0.14f;
        float tFront = (lz0 - zFront) / (zThroat - zFront);
        float tBack = (lz1 - zFront) / (zThroat - zFront);
        float lxFront0 = Mth.lerp(tFront, ix0, tx0), lxFront1 = Mth.lerp(tFront, ix1, tx1);
        float lxBack0 = Mth.lerp(tBack, ix0, tx0), lxBack1 = Mth.lerp(tBack, ix1, tx1);
        for (int i = 1; i <= louvers; i++) {
            float ly = Mth.lerp((float) i / (louvers + 1), ty0, ty1);
            float ly0 = ly - louverHalfH, ly1 = ly + louverHalfH;
            emitUnitQuad(pose, c, lxFront0, ly0, lz0, lxFront0, ly1, lz0, lxFront1, ly1, lz0, lxFront1, ly0, lz0,
                    louverRgb, 0f, 0f, -1f, light, overlay);
            emitUnitQuad(pose, c, lxFront0, ly1, lz0, lxBack0, ly1, lz1, lxBack1, ly1, lz1, lxFront1, ly1, lz0,
                    louverRgb, 0f, 1f, 0f, light, overlay);
            emitUnitQuad(pose, c, lxFront0, ly0, lz0, lxFront1, ly0, lz0, lxBack1, ly0, lz1, lxBack0, ly0, lz1,
                    louverRgb, 0f, -1f, 0f, light, overlay);
        }

        if (interior) {
            // The throat quad is this block's front face, so the block itself never draws one there.
            boxBehind(pose, c, tx0 - 0.25f, ty0, zThroat, tx1 + 0.25f, ty1, zThroat + 0.30f, MOTOR_CUP_RGB,
                    light, overlay);
            emitUnitQuad(pose, c, tx0 - 0.25f, ty0, zThroat, tx0 - 0.25f, ty1, zThroat, tx0, ty1, zThroat,
                    tx0, ty0, zThroat, MOTOR_CUP_RGB, 0f, 0f, -1f, light, overlay);
            emitUnitQuad(pose, c, tx1, ty0, zThroat, tx1, ty1, zThroat, tx1 + 0.25f, ty1, zThroat,
                    tx1 + 0.25f, ty0, zThroat, MOTOR_CUP_RGB, 0f, 0f, -1f, light, overlay);
            float driverR = Math.min(hw * 0.72f, 0.85f) / 16f;
            float cx = at(d.x());
            for (float cyOff : new float[]{-hh * 0.42f, hh * 0.42f}) {
                float cy = at(d.y() + cyOff);
                Mesh.emitOffsetCylinderShell(pose, c, cx, cy, driverR, at(zThroat + 0.28f), at(zThroat + 1.05f),
                        MOTOR_CUP_RGB, light, overlay);
                Mesh.emitOffsetDisc(pose, c, cx, cy, driverR, at(zThroat + 1.05f), MOTOR_CAP_RGB, 1f, light, overlay);
            }
        }
    }

    static void portSlot(Driver d, float baffleZ, boolean interior, PoseStack.Pose pose, VertexConsumer c,
                         int light, int overlay) {
        float hw = d.size() / 2f;
        float hh = d.height() / 2f;
        float x0 = d.x() - hw, x1 = d.x() + hw;
        float y0 = d.y() - hh, y1 = d.y() + hh;
        float rim = 0.20f;
        float wall = 0.22f;
        float ix0 = x0 + rim, ix1 = x1 - rim;
        float iy0 = y0 + rim, iy1 = y1 - rim;
        float zFront = baffleZ - 0.12f;
        float zLip = baffleZ + 0.02f;
        float ductDepth = d.depth() > 0f ? d.depth() : 4.2f;
        float zInner = baffleZ + ductDepth;

        Mesh.emitBoxUnits(pose, c, x0, y1 - rim, zFront, x1, y1, zLip, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, y0, zFront, x1, y0 + rim, zLip, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, x0, iy0, zFront, ix0, iy1, zLip, HORN_FLANGE_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ix1, iy0, zFront, x1, iy1, zLip, HORN_FLANGE_RGB, light, overlay);

        if (d.kind() == Kind.SHELF_PORT && interior) {
            return;
        }

        // The duct starts behind the flange, whose inner faces line its mouth; two faces in one plane flicker.
        emitUnitQuad(pose, c, ix0, iy0, zLip, ix0, iy1, zLip, ix0, iy1, zInner, ix0, iy0, zInner,
                0x131518, 1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, ix1, iy0, zInner, ix1, iy1, zInner, ix1, iy1, zLip, ix1, iy0, zLip,
                0x131518, -1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, ix0, iy1, zLip, ix1, iy1, zLip, ix1, iy1, zInner, ix0, iy1, zInner,
                0x17191D, 0f, -1f, 0f, light, overlay);
        emitUnitQuad(pose, c, ix0, iy0, zInner, ix1, iy0, zInner, ix1, iy0, zLip, ix0, iy0, zLip,
                0x0F1114, 0f, 1f, 0f, light, overlay);

        if (!interior) {
            emitUnitQuad(pose, c, ix0, iy0, zInner, ix0, iy1, zInner, ix1, iy1, zInner, ix1, iy0, zInner,
                    0x060708, 0f, 0f, -1f, light, overlay);
            return;
        }
        // Seen through glass the duct is a tube: its outer walls, its rear rim and a collar round its end.
        float ox0 = ix0 - wall, ox1 = ix1 + wall, oy0 = iy0 - wall, oy1 = iy1 + wall;
        emitUnitQuad(pose, c, ox0, oy0, zInner, ox0, oy1, zInner, ox0, oy1, zLip, ox0, oy0, zLip,
                MOTOR_CUP_RGB, -1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, ox1, oy0, zLip, ox1, oy1, zLip, ox1, oy1, zInner, ox1, oy0, zInner,
                MOTOR_CUP_RGB, 1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, ox0, oy1, zInner, ox1, oy1, zInner, ox1, oy1, zLip, ox0, oy1, zLip,
                MOTOR_CUP_RGB, 0f, 1f, 0f, light, overlay);
        emitUnitQuad(pose, c, ox0, oy0, zLip, ox1, oy0, zLip, ox1, oy0, zInner, ox0, oy0, zInner,
                MOTOR_CUP_RGB, 0f, -1f, 0f, light, overlay);
        emitUnitQuad(pose, c, ox1, oy0, zInner, ox1, oy1, zInner, ix1, iy1, zInner, ix1, iy0, zInner,
                MOTOR_CUP_RGB, 0f, 0f, 1f, light, overlay);
        emitUnitQuad(pose, c, ix0, iy0, zInner, ix0, iy1, zInner, ox0, oy1, zInner, ox0, oy0, zInner,
                MOTOR_CUP_RGB, 0f, 0f, 1f, light, overlay);
        emitUnitQuad(pose, c, ix0, iy1, zInner, ix1, iy1, zInner, ox1, oy1, zInner, ox0, oy1, zInner,
                MOTOR_CUP_RGB, 0f, 0f, 1f, light, overlay);
        emitUnitQuad(pose, c, ox0, oy0, zInner, ox1, oy0, zInner, ix1, iy0, zInner, ix0, iy0, zInner,
                MOTOR_CUP_RGB, 0f, 0f, 1f, light, overlay);
        float flare = 0.24f;
        float c0 = zInner - 0.35f, c1 = zInner + 0.12f;
        Mesh.emitBoxUnits(pose, c, ox0 - flare, oy1, c0, ox1 + flare, oy1 + flare, c1, MOTOR_CAP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ox0 - flare, oy0 - flare, c0, ox1 + flare, oy0, c1, MOTOR_CAP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ox0 - flare, oy0, c0, ox0, oy1, c1, MOTOR_CAP_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, ox1, oy0, c0, ox1 + flare, oy1, c1, MOTOR_CAP_RGB, light, overlay);
    }

    private static void boxBehind(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float z0,
                                  float x1, float y1, float z1, int rgb, int light, int overlay) {
        emitUnitQuad(pose, c, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, rgb, 0f, 0f, 1f, light, overlay);
        emitUnitQuad(pose, c, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, rgb, -1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, rgb, 1f, 0f, 0f, light, overlay);
        emitUnitQuad(pose, c, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, rgb, 0f, 1f, 0f, light, overlay);
        emitUnitQuad(pose, c, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, rgb, 0f, -1f, 0f, light, overlay);
    }

    private static void emitUnitQuad(PoseStack.Pose pose, VertexConsumer c,
                                     float x0, float y0, float z0, float x1, float y1, float z1,
                                     float x2, float y2, float z2, float x3, float y3, float z3,
                                     int rgb, float nx, float ny, float nz, int light, int overlay) {
        Mesh.emitQuad(pose, c, at(x0), at(y0), at(z0), at(x1), at(y1), at(z1),
                at(x2), at(y2), at(z2), at(x3), at(y3), at(z3), rgb, 255, nx, ny, nz, light, overlay);
    }

    private static void revolve(PoseStack.Pose pose, VertexConsumer c, Driver d, float baffleZ,
                                float[] radii, float[] depths, int[] colours, boolean smoothProfile,
                                int light, int overlay) {
        int segments = 28;
        float r = d.size();
        int count = radii.length;
        float[] ringNr = new float[count];
        float[] ringNz = new float[count];
        if (smoothProfile) {
            for (int k = 0; k < count; k++) {
                int a = Math.max(0, k - 1);
                int b = Math.min(count - 1, k + 1);
                float dr = (radii[b] - radii[a]) * r;
                float dz = depths[b] - depths[a];
                float len = Mth.sqrt(dr * dr + dz * dz);
                if (radii[k] <= 1e-6f || len < 1e-6f) {
                    ringNr[k] = 0f;
                    ringNz[k] = -1f;
                } else {
                    ringNr[k] = -dz / len;
                    ringNz[k] = dr / len;
                }
            }
        }
        Vector3f n0 = new Vector3f();
        Vector3f n1 = new Vector3f();
        Vector3f n2 = new Vector3f();
        Vector3f n3 = new Vector3f();
        for (int band = 0; band < count - 1; band++) {
            float r0 = radii[band] * r, r1 = radii[band + 1] * r;
            float z0 = depths[band], z1 = depths[band + 1];
            float nr0, nz0, nr1, nz1;
            if (smoothProfile) {
                nr0 = ringNr[band];
                nz0 = ringNz[band];
                nr1 = ringNr[band + 1];
                nz1 = ringNz[band + 1];
            } else {
                float dr = r1 - r0, dz = z1 - z0;
                float len = Mth.sqrt(dr * dr + dz * dz);
                nr0 = nr1 = len > 0 ? -dz / len : 0f;
                nz0 = nz1 = len > 0 ? dr / len : -1f;
            }
            for (int i = 0; i < segments; i++) {
                float a0 = (float) (Math.PI * 2.0 * i / segments);
                float a1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
                float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
                pose.transformNormal(c0 * nr0, s0 * nr0, nz0, n0);
                pose.transformNormal(c0 * nr1, s0 * nr1, nz1, n1);
                pose.transformNormal(c1 * nr1, s1 * nr1, nz1, n2);
                pose.transformNormal(c1 * nr0, s1 * nr0, nz0, n3);
                Mesh.addTintedVertex(c, pose, at(d.x() + c0 * r0), at(d.y() + s0 * r0), at(baffleZ + z0),
                        0, 1, colours[band], 255, n0.x(), n0.y(), n0.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, at(d.x() + c0 * r1), at(d.y() + s0 * r1), at(baffleZ + z1),
                        0, 0, colours[band], 255, n1.x(), n1.y(), n1.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, at(d.x() + c1 * r1), at(d.y() + s1 * r1), at(baffleZ + z1),
                        1, 0, colours[band], 255, n2.x(), n2.y(), n2.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, at(d.x() + c1 * r0), at(d.y() + s1 * r0), at(baffleZ + z0),
                        1, 1, colours[band], 255, n3.x(), n3.y(), n3.z(), light, overlay);
            }
        }
    }
}
