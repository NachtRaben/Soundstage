package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.core.PackedLight;
import com.nachtraben.soundstage.core.WooferKinematics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class WooferRenderer {
    private WooferRenderer() {}

    enum Style {
        SQUARE_SUB, ROUND_MID, ROUND_PHASE_PLUG, ROUND_STUDIO, PAPER;

        boolean isRound() {
            return this != SQUARE_SUB;
        }

        boolean hasPhasePlug() {
            return this == ROUND_PHASE_PLUG;
        }
    }

    private static final float FLANGE_BACK_Z = -0.372f;
    // A ring sinks a little into the board it sits on, so no sliver of gap opens between them; its back is hidden.
    private static final float RING_SEAT = 0.006f;
    // The basket's front rim stops inside the opening; beyond it lies within the ring and the board.
    private static final float BASKET_RIM_OUTER = WooferKinematics.FRAME_OPENING_HALF - 0.005f;
    private static final float MID_PLATE_RADIUS = 0.300f;
    private static final float MID_MAGNET_RADIUS = 0.285f;

    private static final int PLATE_RGB = 0x4A5159;
    private static final int FERRITE_RGB = 0x2A2C30;
    private static final int BOOT_RGB = 0x141517;
    private static final int BADGE_RGB = 0xB8BDC3;
    private static final int BASKET_RGB = 0x343B43;
    private static final int SPIDER_TROUGH_RGB = 0x8F673D;
    private static final int SPIDER_CREST_RGB = 0xC2945D;
    private static final int BACKING_RGB = 0x12161A;
    private static final int COPPER_LIGHT_RGB = 0xD47634;
    private static final int COPPER_DARK_RGB = 0x9E4E1B;
    private static final int TINSEL_RGB = 0xD89A5A;
    private static final int TERMINAL_RGB = 0xC9A64B;
    private static final int PHASE_PLUG_BASE_RGB = 0x8C939B;
    private static final int PHASE_PLUG_TIP_RGB = 0xC8CED4;

    static float driverScale(float widthUnits) {
        return (widthUnits / 32f) / WooferKinematics.FLANGE_OUTER_HALF;
    }

    static float openingHalfUnits(float widthUnits) {
        return widthUnits / 2f * WooferKinematics.FRAME_OPENING_HALF / WooferKinematics.FLANGE_OUTER_HALF;
    }

    private static final WooferKinematics.Pose AT_REST = WooferKinematics.atExcursion(0.0f);

    static void renderFrontStatic(float widthUnits, float centerX, float centerY, float baffleZ,
                                  boolean interior, PoseStack poseStack, GeometrySink sink,
                                  int light, int overlay) {
        renderFrontStatic(Style.SQUARE_SUB, widthUnits, centerX, centerY, baffleZ, interior, poseStack, sink,
                light, overlay);
    }

    static void renderFrontStatic(Style style, float widthUnits, float centerX, float centerY, float baffleZ,
                                  boolean interior, PoseStack poseStack, GeometrySink sink,
                                  int light, int overlay) {
        poseStack.pushPose();
        mountFront(poseStack, widthUnits, centerX, centerY, baffleZ);
        emitStaticAssembly(style, interior, sink, light, overlay);
        poseStack.popPose();
    }

    // Places a front-firing driver's frame so its flange's back lies on the board's front face at baffleZ.
    static void mountFront(PoseStack poseStack, float widthUnits, float centerX, float centerY, float baffleZ) {
        float scale = driverScale(widthUnits);
        poseStack.translate(CabinetRenderer.at(centerX), CabinetRenderer.at(centerY),
                CabinetRenderer.at(baffleZ) - FLANGE_BACK_Z * scale);
        poseStack.scale(scale, scale, scale);
    }

    static void renderRearStatic(Style style, float widthUnits, float centerX, float centerY, float backZ,
                                 boolean interior, PoseStack poseStack, GeometrySink sink,
                                 int light, int overlay) {
        float scale = driverScale(widthUnits);
        poseStack.pushPose();
        poseStack.translate(CabinetRenderer.at(centerX), CabinetRenderer.at(centerY), CabinetRenderer.at(backZ));
        poseStack.mulPose(Axis.YP.rotationDegrees(180f));
        poseStack.translate(0f, 0f, -FLANGE_BACK_Z * scale);
        poseStack.scale(scale, scale, scale);
        emitStaticAssembly(style, interior, sink, light, overlay);
        poseStack.popPose();
    }

    private static void emitStaticAssembly(Style style, boolean interior, GeometrySink sink, int light, int overlay) {
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                staticAssembly(style, interior, pose, consumer, light, overlay)));
    }

    static void staticAssembly(Style style, boolean interior, PoseStack.Pose pose, VertexConsumer consumer,
                               int light, int overlay) {
        if (style == Style.PAPER) {
            renderAluminumMountingRing(pose, consumer, AT_REST.frameZ(), FLANGE_BACK_Z, light, overlay);
        } else if (style.isRound()) {
            renderCircularMountingRing(pose, consumer, AT_REST.frameZ(), light, overlay);
        } else {
            renderMountingRing(pose, consumer, AT_REST.frameZ(), light, overlay);
        }
        if (style.hasPhasePlug()) {
            renderPhasePlug(pose, consumer, AT_REST, light, overlay);
        }
        if (interior) {
            if (style.isRound()) {
                renderCircularBasket(pose, consumer, light, overlay);
                renderCompactMotor(pose, consumer, AT_REST, light, overlay);
            } else {
                renderBasket(pose, consumer, light, overlay);
                renderMotor(pose, consumer, AT_REST, light, overlay);
            }
        }
    }

    static void renderFrontDynamic(Style style, float excursion, float widthUnits, float centerX,
                                   float centerY,
                                   float baffleZ, boolean interior, PoseStack poseStack,
                                   GeometrySink sink, int light, int overlay) {
        poseStack.pushPose();
        mountFront(poseStack, widthUnits, centerX, centerY, baffleZ);
        emitMovingAssembly(poseStack, sink, style, WooferKinematics.displacement(excursion), interior, light,
                overlay);
        poseStack.popPose();
    }

    static void renderRearDynamic(Style style, float excursion, float widthUnits, float centerX, float centerY,
                                  float backZ, boolean interior, PoseStack poseStack,
                                  GeometrySink sink, int light, int overlay) {
        float scale = driverScale(widthUnits);
        poseStack.pushPose();
        poseStack.translate(CabinetRenderer.at(centerX), CabinetRenderer.at(centerY), CabinetRenderer.at(backZ));
        poseStack.mulPose(Axis.YP.rotationDegrees(180f));
        poseStack.translate(0f, 0f, -FLANGE_BACK_Z * scale);
        poseStack.scale(scale, scale, scale);
        emitMovingAssembly(poseStack, sink, style, WooferKinematics.displacement(excursion), interior, light,
                overlay);
        poseStack.popPose();
    }

    static void renderCircularMountingRing(PoseStack.Pose pose, VertexConsumer consumer, float z,
                                           int light, int overlay) {
        int segments = 36;
        float back = FLANGE_BACK_Z + RING_SEAT;
        float outerR = WooferKinematics.FLANGE_OUTER_HALF;
        float innerR = WooferKinematics.FRAME_OPENING_HALF;
        Vector3f n0 = new Vector3f();
        Vector3f n1 = new Vector3f();
        for (int i = 0; i < segments; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segments);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            Mesh.emitQuad(pose, consumer,
                    c1 * innerR, s1 * innerR, z, c1 * outerR, s1 * outerR, z,
                    c0 * outerR, s0 * outerR, z, c0 * innerR, s0 * innerR, z,
                    0x2C3138, 255, 0, 0, -1, light, overlay);
            pose.transformNormal(c0, s0, 0f, n0);
            pose.transformNormal(c1, s1, 0f, n1);
            Mesh.addTintedVertex(consumer, pose, c1 * outerR, s1 * outerR, z, 0, 0, 0x394048, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * outerR, s1 * outerR, back, 0, 1, 0x394048, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * outerR, s0 * outerR, back, 1, 1, 0x394048, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * outerR, s0 * outerR, z, 1, 0, 0x394048, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            pose.transformNormal(-c0, -s0, 0f, n0);
            pose.transformNormal(-c1, -s1, 0f, n1);
            Mesh.addTintedVertex(consumer, pose, c0 * innerR, s0 * innerR, z, 0, 0, 0x1B2025, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * innerR, s0 * innerR, back, 0, 1, 0x1B2025, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * innerR, s1 * innerR, back, 1, 1, 0x1B2025, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * innerR, s1 * innerR, z, 1, 0, 0x1B2025, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
        }
        for (int i = 0; i < 4; i++) {
            float angle = (float) (Math.PI * 2.0 * (i + 0.5) / 4.0);
            float sx = Mth.cos(angle) * 0.456f, sy = Mth.sin(angle) * 0.456f;
            Mesh.emitOffsetDisc(pose, consumer, sx, sy, 0.015f, z - 0.004f, 0x565D66, -1, light, overlay);
            Mesh.emitOffsetDisc(pose, consumer, sx, sy, 0.008f, z - 0.006f, 0x1A1E23, -1, light, overlay);
        }
    }

    private static final float[] PLUG_RADII = {0.110f, 0.112f, 0.106f, 0.088f, 0.058f, 0.024f, 0.0f};
    private static final float[] PLUG_Z = {-0.112f, -0.252f, -0.296f, -0.328f, -0.350f, -0.362f, -0.366f};

    static void renderPhasePlug(PoseStack.Pose pose, VertexConsumer consumer, WooferKinematics.Pose woofer,
                                int light, int overlay) {
        int count = PLUG_RADII.length;
        float[] nr = new float[count];
        float[] nz = new float[count];
        smoothProfileNormals(PLUG_RADII, PLUG_Z, 1f, nr, nz);
        int segments = 24;
        Vector3f n0 = new Vector3f(), n1 = new Vector3f(), n2 = new Vector3f(), n3 = new Vector3f();
        for (int band = 0; band < count - 1; band++) {
            float r0 = PLUG_RADII[band], r1 = PLUG_RADII[band + 1];
            float z0 = PLUG_Z[band], z1 = PLUG_Z[band + 1];
            int rgb0 = lerpRgb(PHASE_PLUG_BASE_RGB, PHASE_PLUG_TIP_RGB, band / (float) (count - 1));
            int rgb1 = lerpRgb(PHASE_PLUG_BASE_RGB, PHASE_PLUG_TIP_RGB, (band + 1) / (float) (count - 1));
            for (int i = 0; i < segments; i++) {
                float a0 = (float) (Math.PI * 2.0 * i / segments);
                float a1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
                float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
                pose.transformNormal(c0 * nr[band], s0 * nr[band], nz[band], n0);
                pose.transformNormal(c0 * nr[band + 1], s0 * nr[band + 1], nz[band + 1], n1);
                pose.transformNormal(c1 * nr[band + 1], s1 * nr[band + 1], nz[band + 1], n2);
                pose.transformNormal(c1 * nr[band], s1 * nr[band], nz[band], n3);
                Mesh.addTintedVertex(consumer, pose, c0 * r0, s0 * r0, z0, 0, 1, rgb0, 255,
                        n0.x(), n0.y(), n0.z(), light, overlay);
                Mesh.addTintedVertex(consumer, pose, c0 * r1, s0 * r1, z1, 0, 0, rgb1, 255,
                        n1.x(), n1.y(), n1.z(), light, overlay);
                Mesh.addTintedVertex(consumer, pose, c1 * r1, s1 * r1, z1, 1, 0, rgb1, 255,
                        n2.x(), n2.y(), n2.z(), light, overlay);
                Mesh.addTintedVertex(consumer, pose, c1 * r0, s1 * r0, z0, 1, 1, rgb0, 255,
                        n3.x(), n3.y(), n3.z(), light, overlay);
            }
        }
    }

    static void renderCircularBasket(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay) {
        float landingZ = AT_REST.spiderOuterZ() - 0.002f;
        float plateFront = AT_REST.magnetFrontZ() + WooferKinematics.TOP_PLATE_FRONT_OFFSET;
        float z0 = FLANGE_BACK_Z + RING_SEAT;
        float z1 = landingZ - 0.010f;
        float z2 = plateFront + 0.004f;
        float r0 = 0.452f;
        float r1 = 0.422f;
        float r2 = MID_PLATE_RADIUS - 0.012f;
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                float rx = sx * Mth.SQRT_OF_TWO / 2f, ry = sy * Mth.SQRT_OF_TWO / 2f;
                emitCurvedSpoke(pose, consumer, rx, ry, r0, r1, r2, z0, z1, z2, light, overlay);
            }
        }
        Mesh.emitAnnulus(pose, consumer, 0.388f, BASKET_RIM_OUTER, FLANGE_BACK_Z + 0.002f, BASKET_RGB, 1, light,
                overlay);

        float landingOuter = WooferKinematics.SPIDER_OUTER_RADIUS + 0.014f;
        Mesh.emitCylinderShell(pose, consumer, landingOuter, landingZ - 0.012f, landingZ + 0.014f,
                BASKET_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.SPIDER_LANDING_INNER_RADIUS, landingOuter,
                landingZ - 0.012f, BASKET_RGB, -1, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.SPIDER_LANDING_INNER_RADIUS, landingOuter,
                landingZ + 0.014f, BASKET_RGB, 1, light, overlay);

        float lugR = WooferKinematics.SPIDER_OUTER_RADIUS + 0.010f;
        float lugZ = AT_REST.spiderOuterZ() - 0.012f;
        for (float degrees : TINSEL_ANGLES) {
            float a = (float) Math.toRadians(degrees);
            float cx = Mth.cos(a) * lugR, cy = Mth.sin(a) * lugR;
            Mesh.emitBox(pose, consumer, cx - 0.014f, cy - 0.014f, lugZ - 0.008f,
                    cx + 0.014f, cy + 0.014f, lugZ + 0.010f, TERMINAL_RGB, light, overlay);
        }
    }

    static void renderCompactMotor(PoseStack.Pose pose, VertexConsumer consumer,
                                   WooferKinematics.Pose woofer, int light, int overlay) {
        float plate = MID_PLATE_RADIUS;
        float magnet = MID_MAGNET_RADIUS;
        float topFront = woofer.magnetFrontZ() + WooferKinematics.TOP_PLATE_FRONT_OFFSET;
        float topBack = woofer.magnetFrontZ() + WooferKinematics.TOP_PLATE_BACK_OFFSET;
        float backPlateFront = topBack + 0.088f;
        float backPlateBack = backPlateFront + 0.028f;
        float rear = backPlateBack + 0.016f;

        Mesh.emitCylinderShell(pose, consumer, plate, topFront, topBack, PLATE_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.TOP_PLATE_GAP_RADIUS, plate, topFront,
                PLATE_RGB, -1, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.TOP_PLATE_GAP_RADIUS, topFront, topBack,
                0x23272C, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, topBack, PLATE_RGB, 1, light, overlay);

        Mesh.emitCylinderShell(pose, consumer, magnet, topBack, backPlateFront, FERRITE_RGB, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, plate, backPlateFront, backPlateBack, PLATE_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, backPlateFront, PLATE_RGB, -1, light, overlay);
        float boot = plate - 0.024f;
        Mesh.emitAnnulus(pose, consumer, boot, plate, backPlateBack, PLATE_RGB, 1, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, boot, backPlateBack - 0.003f, rear, BOOT_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, 0.055f, boot, rear, BOOT_RGB, 1, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, consumer, 0, 0, 0.055f, rear - 0.028f, rear, 0x050607, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, 0, 0, 0.055f, rear - 0.028f, 0x050607, 1, light, overlay);

        float poleFront = topFront - 0.008f;
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.POLE_RADIUS, poleFront, topBack,
                0x626A73, light, overlay);
        Mesh.emitAnnulus(pose, consumer, 0.045f, WooferKinematics.POLE_RADIUS, poleFront,
                0x626A73, -1, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, 0, 0, 0.045f, poleFront + 0.030f, 0x050607, -1, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, consumer, 0, 0, 0.045f, poleFront, poleFront + 0.030f,
                0x050607, light, overlay);
    }

    static void renderMountingRing(PoseStack.Pose pose, VertexConsumer consumer, float z,
                                   int light, int overlay) {
        int segments = 32;
        float back = FLANGE_BACK_Z + RING_SEAT;
        float outerHalf = WooferKinematics.FLANGE_OUTER_HALF;
        float[] sideNormal = new float[2];
        for (int i = 0; i < segments; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segments);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
            Mesh.Point2 outer0 = Mesh.roundedPoint(a0, outerHalf);
            Mesh.Point2 outer1 = Mesh.roundedPoint(a1, outerHalf);
            Mesh.Point2 inner0 = Mesh.roundedPoint(a0, WooferKinematics.FRAME_OPENING_HALF);
            Mesh.Point2 inner1 = Mesh.roundedPoint(a1, WooferKinematics.FRAME_OPENING_HALF);
            Mesh.Point2 mid = Mesh.unitRoundedPoint((a0 + a1) * 0.5f);
            WooferKinematics.outlineNormal(mid.x(), mid.y(), 1f, sideNormal);
            Mesh.emitQuad(pose, consumer,
                    inner1.x(), inner1.y(), z,
                    outer1.x(), outer1.y(), z,
                    outer0.x(), outer0.y(), z,
                    inner0.x(), inner0.y(), z,
                    0x30363D, 255, 0, 0, -1, light, overlay);
            Mesh.emitQuad(pose, consumer,
                    outer0.x(), outer0.y(), z,
                    outer0.x(), outer0.y(), back,
                    outer1.x(), outer1.y(), back,
                    outer1.x(), outer1.y(), z,
                    0x3B424A, 255, sideNormal[0], sideNormal[1], 0, light, overlay);
            Mesh.emitQuad(pose, consumer,
                    inner1.x(), inner1.y(), z,
                    inner1.x(), inner1.y(), back,
                    inner0.x(), inner0.y(), back,
                    inner0.x(), inner0.y(), z,
                    0x1E2328, 255, -sideNormal[0], -sideNormal[1], 0, light, overlay);
        }
        for (int i = 0; i < 8; i++) {
            float angle = (float) (Math.PI * 2.0 * (i + 0.5) / 8.0);
            Mesh.Point2 screw = Mesh.roundedPoint(angle, 0.458f);
            Mesh.emitOffsetCylinderShell(pose, consumer, screw.x(), screw.y(), 0.014f,
                    z - 0.010f, z - 0.002f, 0x8B949E, light, overlay);
            Mesh.emitOffsetDisc(pose, consumer, screw.x(), screw.y(), 0.014f,
                    z - 0.011f, 0x1C2025, -1, light, overlay);
        }
    }

    private static final int BASKET_SPOKE_SEGMENTS = 6;

    static void renderBasket(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay) {
        float landingZ = AT_REST.spiderOuterZ() - 0.002f;
        float plateFront = AT_REST.magnetFrontZ() + WooferKinematics.TOP_PLATE_FRONT_OFFSET;
        float z0 = FLANGE_BACK_Z + RING_SEAT;
        float z1 = landingZ - 0.010f;
        float z2 = plateFront + 0.004f;
        float r0 = 0.502f;
        float r1 = 0.458f;
        float r2 = WooferKinematics.PLATE_RADIUS - 0.012f;
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                float rx = sx * Mth.SQRT_OF_TWO / 2f, ry = sy * Mth.SQRT_OF_TWO / 2f;
                emitCurvedSpoke(pose, consumer, rx, ry, r0, r1, r2, z0, z1, z2, light, overlay);
            }
        }
        Mesh.renderRoundedAnnulus(pose, consumer, 0.382f, BASKET_RIM_OUTER, FLANGE_BACK_Z + 0.002f,
                BASKET_RGB, 1, light, overlay);

        float landingOuter = WooferKinematics.SPIDER_OUTER_RADIUS + 0.018f;
        Mesh.emitCylinderShell(pose, consumer, landingOuter, landingZ - 0.014f, landingZ + 0.016f,
                BASKET_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.SPIDER_LANDING_INNER_RADIUS, landingOuter,
                landingZ - 0.014f, BASKET_RGB, -1, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.SPIDER_LANDING_INNER_RADIUS, landingOuter,
                landingZ + 0.016f, BASKET_RGB, 1, light, overlay);

        float lugR = WooferKinematics.SPIDER_OUTER_RADIUS + 0.012f;
        float lugZ = AT_REST.spiderOuterZ() - 0.012f;
        for (float degrees : TINSEL_ANGLES) {
            float a = (float) Math.toRadians(degrees);
            float cx = Mth.cos(a) * lugR, cy = Mth.sin(a) * lugR;
            Mesh.emitBox(pose, consumer, cx - 0.016f, cy - 0.016f, lugZ - 0.008f,
                    cx + 0.016f, cy + 0.016f, lugZ + 0.012f, TERMINAL_RGB, light, overlay);
        }
    }

    private static void emitCurvedSpoke(PoseStack.Pose pose, VertexConsumer consumer, float rx, float ry,
                                        float r0, float r1, float r2, float z0, float z1, float z2,
                                        int light, int overlay) {
        float tx = -ry;
        float ty = rx;
        float[][][] rings = new float[BASKET_SPOKE_SEGMENTS + 1][][];
        float[] radii = new float[BASKET_SPOKE_SEGMENTS + 1];
        float[] depths = new float[BASKET_SPOKE_SEGMENTS + 1];
        for (int i = 0; i <= BASKET_SPOKE_SEGMENTS; i++) {
            float t = (float) i / BASKET_SPOKE_SEGMENTS;
            float mt = 1f - t;
            float r = mt * mt * r0 + 2f * mt * t * r1 + t * t * r2;
            float z = mt * mt * z0 + 2f * mt * t * z1 + t * t * z2;
            radii[i] = r;
            depths[i] = z;
            float tangentHalf = Mth.lerp(t, 0.088f, 0.058f);
            float radialHalf = Mth.lerp(t, 0.030f, 0.034f);
            rings[i] = Mesh.beamCorners(rx * r, ry * r, z, tangentHalf, radialHalf, tx, ty, rx, ry);
        }
        float[] ringNr = new float[BASKET_SPOKE_SEGMENTS + 1];
        float[] ringNz = new float[BASKET_SPOKE_SEGMENTS + 1];
        for (int i = 0; i <= BASKET_SPOKE_SEGMENTS; i++) {
            int aIdx = Math.max(0, i - 1);
            int bIdx = Math.min(BASKET_SPOKE_SEGMENTS, i + 1);
            float dr = radii[bIdx] - radii[aIdx];
            float dz = depths[bIdx] - depths[aIdx];
            float len = Mth.sqrt(dr * dr + dz * dz);
            ringNr[i] = dz / len;
            ringNz[i] = -dr / len;
        }
        Vector3f nA = new Vector3f();
        Vector3f nB = new Vector3f();
        for (int i = 0; i < BASKET_SPOKE_SEGMENTS; i++) {
            float[][] a = rings[i];
            float[][] b = rings[i + 1];
            pose.transformNormal(rx * ringNr[i], ry * ringNr[i], ringNz[i], nA);
            pose.transformNormal(rx * ringNr[i + 1], ry * ringNr[i + 1], ringNz[i + 1], nB);
            emitSmoothSpokeQuad(pose, consumer, a[0], b[0], b[1], a[1], nA, nB, light, overlay);
            Mesh.emitQuad(pose, consumer,
                    a[1][0], a[1][1], a[1][2], b[1][0], b[1][1], b[1][2],
                    b[2][0], b[2][1], b[2][2], a[2][0], a[2][1], a[2][2],
                    BASKET_RGB, 255, -tx, -ty, 0f, light, overlay);
            pose.transformNormal(-rx * ringNr[i], -ry * ringNr[i], -ringNz[i], nA);
            pose.transformNormal(-rx * ringNr[i + 1], -ry * ringNr[i + 1], -ringNz[i + 1], nB);
            emitSmoothSpokeQuad(pose, consumer, a[2], b[2], b[3], a[3], nA, nB, light, overlay);
            Mesh.emitQuad(pose, consumer,
                    a[3][0], a[3][1], a[3][2], b[3][0], b[3][1], b[3][2],
                    b[0][0], b[0][1], b[0][2], a[0][0], a[0][1], a[0][2],
                    BASKET_RGB, 255, tx, ty, 0f, light, overlay);
        }
        float[][] front = rings[0];
        Mesh.emitQuad(pose, consumer,
                front[3][0], front[3][1], front[3][2], front[2][0], front[2][1], front[2][2],
                front[1][0], front[1][1], front[1][2], front[0][0], front[0][1], front[0][2],
                BASKET_RGB, 255, 0, 0, -1, light, overlay);
        float[][] back = rings[BASKET_SPOKE_SEGMENTS];
        Mesh.emitQuad(pose, consumer,
                back[0][0], back[0][1], back[0][2], back[1][0], back[1][1], back[1][2],
                back[2][0], back[2][1], back[2][2], back[3][0], back[3][1], back[3][2],
                BASKET_RGB, 255, 0, 0, 1, light, overlay);
    }

    private static void emitSmoothSpokeQuad(PoseStack.Pose pose, VertexConsumer consumer,
                                            float[] p0, float[] p1, float[] p2, float[] p3,
                                            Vector3f nA, Vector3f nB, int light, int overlay) {
        Mesh.addTintedVertex(consumer, pose, p0[0], p0[1], p0[2], 0, 0, BASKET_RGB, 255,
                nA.x(), nA.y(), nA.z(), light, overlay);
        Mesh.addTintedVertex(consumer, pose, p1[0], p1[1], p1[2], 0, 1, BASKET_RGB, 255,
                nB.x(), nB.y(), nB.z(), light, overlay);
        Mesh.addTintedVertex(consumer, pose, p2[0], p2[1], p2[2], 1, 1, BASKET_RGB, 255,
                nB.x(), nB.y(), nB.z(), light, overlay);
        Mesh.addTintedVertex(consumer, pose, p3[0], p3[1], p3[2], 1, 0, BASKET_RGB, 255,
                nA.x(), nA.y(), nA.z(), light, overlay);
    }

    static void renderMotor(PoseStack.Pose pose, VertexConsumer consumer,
                            WooferKinematics.Pose woofer, int light, int overlay) {
        float plate = WooferKinematics.PLATE_RADIUS;
        float magnet = WooferKinematics.MAGNET_RADIUS;
        float topFront = woofer.magnetFrontZ() + WooferKinematics.TOP_PLATE_FRONT_OFFSET;
        float topBack = woofer.magnetFrontZ() + WooferKinematics.TOP_PLATE_BACK_OFFSET;
        float rear = woofer.magnetBackZ();

        Mesh.emitCylinderShell(pose, consumer, plate, topFront, topBack, PLATE_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.TOP_PLATE_GAP_RADIUS, plate, topFront,
                PLATE_RGB, -1, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.TOP_PLATE_GAP_RADIUS, topFront, topBack,
                0x23272C, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, topBack, PLATE_RGB, 1, light, overlay);

        float spacerFront = topBack + 0.090f, spacerBack = spacerFront + 0.025f;
        float backPlateFront = spacerBack + 0.090f, backPlateBack = backPlateFront + 0.030f;
        Mesh.emitCylinderShell(pose, consumer, magnet, topBack, spacerFront, FERRITE_RGB, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, plate, spacerFront, spacerBack, PLATE_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, spacerFront, PLATE_RGB, -1, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, spacerBack, PLATE_RGB, 1, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, magnet, spacerBack, backPlateFront, FERRITE_RGB, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, plate, backPlateFront, backPlateBack, PLATE_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, magnet, plate, backPlateFront, PLATE_RGB, -1, light, overlay);
        float boot = plate - 0.030f;
        Mesh.emitAnnulus(pose, consumer, boot, plate, backPlateBack, PLATE_RGB, 1, light, overlay);

        Mesh.emitCylinderShell(pose, consumer, boot, backPlateBack - 0.004f, rear, BOOT_RGB, light, overlay);
        Mesh.emitAnnulus(pose, consumer, 0.070f, boot, rear, BOOT_RGB, 1, light, overlay);
        Mesh.emitAnnulus(pose, consumer, 0.200f, 0.235f, rear + 0.002f, BADGE_RGB, 1, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, consumer, 0, 0, 0.070f, rear - 0.040f, rear, 0x050607, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, 0, 0, 0.070f, rear - 0.040f, 0x050607, 1, light, overlay);

        float poleFront = topFront - 0.008f;
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.POLE_RADIUS, poleFront, topBack,
                0x626A73, light, overlay);
        Mesh.emitAnnulus(pose, consumer, 0.045f, WooferKinematics.POLE_RADIUS, poleFront,
                0x626A73, -1, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, 0, 0, 0.045f, poleFront + 0.030f, 0x050607, -1, light, overlay);
        Mesh.emitOffsetCylinderShell(pose, consumer, 0, 0, 0.045f, poleFront, poleFront + 0.030f,
                0x050607, light, overlay);
    }

    // Light is a variant under the key, so every driver of a style at one light shares one assembly and its source.
    private record AssemblyKey(Style style, boolean interior, int overlay) {}

    private static void emitMovingAssembly(PoseStack poseStack, GeometrySink sink, Style style, float displacement,
                                           boolean interior, int light, int overlay) {
        AssemblyKey key = new AssemblyKey(style, interior, overlay);
        StaticMesh.shared().renderDisplaced(key, PackedLight.whole(light), displacement, poseStack, sink, key,
                WooferRenderer::assemblyAtRest, WooferRenderer::assemblyMoving);
    }

    private static void assemblyAtRest(PoseStack scratch, GeometrySink sink, AssemblyKey key, int light) {
        emitAssembly(sink, key.style(), AT_REST, key.interior(), true, light, key.overlay());
    }

    private static void assemblyMoving(PoseStack scratch, GeometrySink sink, AssemblyKey key, int light,
                                       float displacement) {
        emitAssembly(sink, key.style(), WooferKinematics.atDisplacement(displacement), key.interior(), false, light,
                key.overlay());
    }

    private static void emitAssembly(GeometrySink sink, Style style, WooferKinematics.Pose woofer, boolean interior,
                                     boolean weighted, int light, int overlay) {
        RenderType type = weighted ? SoundstageRenderTypes.spider(TextureAtlas.LOCATION_BLOCKS)
                : AtlasSprites.CUTOUT;
        if (style == Style.PAPER) {
            sink.emit(type, AtlasSprites.white((pose, consumer) ->
                    emitPaperAssembly(pose, consumer, woofer, interior, weighted, light, overlay)));
            return;
        }
        GeometrySink.Emitter diaphragm = (pose, consumer) ->
                renderWooferDiaphragm(pose, consumer, style, woofer, weighted, light, overlay);
        GeometrySink.Emitter mapped = switch (style) {
            case SQUARE_SUB -> AtlasSprites.cone(diaphragm);
            case ROUND_STUDIO -> AtlasSprites.studioCone(diaphragm);
            default -> AtlasSprites.midCone(diaphragm);
        };
        sink.emit(type, mapped);
        sink.emit(type, AtlasSprites.white((pose, consumer) -> {
            renderWooferBacking(pose, consumer, style, woofer, !interior, weighted, light, overlay);
            if (interior) {
                renderSpider(pose, consumer, woofer, weighted, light, overlay);
                renderRigidMechanism(pose, consumer, woofer, weighted, light, overlay);
                renderTinselLeads(pose, consumer, woofer, weighted, light, overlay);
            }
        }));
    }

    private static void renderRigidMechanism(PoseStack.Pose pose, VertexConsumer consumer,
                                             WooferKinematics.Pose woofer, boolean weighted,
                                             int light, int overlay) {
        int ov = weighted ? Mesh.weightOverlay(1f) : overlay;
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.FORMER_RADIUS, woofer.formerFrontZ(),
                woofer.formerBackZ(), 0x22262B, light, ov);
        int bands = 4;
        for (int i = 0; i < bands; i++) {
            float z0 = Mth.lerp((float) i / bands, woofer.coilFrontZ(), woofer.coilBackZ());
            float z1 = Mth.lerp((float) (i + 1) / bands, woofer.coilFrontZ(), woofer.coilBackZ());
            int bandRgb = (i & 1) == 0 ? COPPER_LIGHT_RGB : COPPER_DARK_RGB;
            Mesh.emitCylinderShell(pose, consumer, WooferKinematics.COIL_RADIUS, z0, z1, bandRgb, light, ov);
        }
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.FORMER_RADIUS, WooferKinematics.COIL_RADIUS,
                woofer.coilFrontZ(), COPPER_LIGHT_RGB, -1, light, ov);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.FORMER_RADIUS, WooferKinematics.COIL_RADIUS,
                woofer.coilBackZ(), COPPER_DARK_RGB, 1, light, ov);
        renderMovingJoints(pose, consumer, woofer, light, ov);
    }

    // Eight rings a fold, so every crest and trough lies on a ring and each fold is shaded alike.
    private static final int SPIDER_RINGS = 56;
    // How dark the deepest part of a fold's trough is drawn, the shade it would keep from the light around it.
    private static final float SPIDER_TROUGH_SHADE = 0.4f;
    private static final int SPIDER_SEGMENTS = 32;

    private static float spiderDepth(WooferKinematics.Pose woofer, float t) {
        t = Mth.clamp(t, 0f, 1f);
        float envelope = Mth.sqrt(Mth.sin(t * (float) Math.PI));
        return Mth.lerp(t, woofer.spiderInnerZ(), woofer.spiderOuterZ())
                + Mth.sin(t * (float) Math.PI * 2.0f * WooferKinematics.SPIDER_FOLDS)
                * WooferKinematics.SPIDER_FOLD_AMPLITUDE * envelope;
    }

    private static float spiderSlope(WooferKinematics.Pose woofer, float t) {
        float h = 0.5f / SPIDER_RINGS;
        float t0 = Math.max(0f, t - h), t1 = Math.min(1f, t + h);
        return (spiderDepth(woofer, t1) - spiderDepth(woofer, t0))
                / ((t1 - t0) * WooferKinematics.SPIDER_SPAN);
    }

    private static int lerpRgb(int a, int b, float t) {
        int r = Math.round(Mth.lerp(t, (a >> 16) & 0xFF, (b >> 16) & 0xFF));
        int g = Math.round(Mth.lerp(t, (a >> 8) & 0xFF, (b >> 8) & 0xFF));
        int bl = Math.round(Mth.lerp(t, a & 0xFF, b & 0xFF));
        return (r << 16) | (g << 8) | bl;
    }

    static void renderSpider(PoseStack.Pose pose, VertexConsumer consumer,
                             WooferKinematics.Pose woofer, boolean weighted, int light, int overlay) {
        float[] radii = new float[SPIDER_RINGS + 1];
        float[] depths = new float[SPIDER_RINGS + 1];
        float[] slopes = new float[SPIDER_RINGS + 1];
        int[] frontColors = new int[SPIDER_RINGS + 1];
        int[] backColors = new int[SPIDER_RINGS + 1];
        int[] overlays = new int[SPIDER_RINGS + 1];
        for (int i = 0; i <= SPIDER_RINGS; i++) {
            float t = (float) i / SPIDER_RINGS;
            radii[i] = Mth.lerp(t, WooferKinematics.SPIDER_INNER_RADIUS, WooferKinematics.SPIDER_OUTER_RADIUS);
            depths[i] = spiderDepth(woofer, t);
            slopes[i] = spiderSlope(woofer, t);
            float wave = Mth.sin(t * (float) Math.PI * 2.0f * WooferKinematics.SPIDER_FOLDS);
            float envelope = Mth.sqrt(Mth.sin(t * (float) Math.PI));
            frontColors[i] = foldColor(wave, envelope);
            backColors[i] = foldColor(-wave, envelope);
            overlays[i] = weighted ? Mesh.weightOverlay(1f - t) | WooferKinematics.SPIDER_CODE << 16 : overlay;
        }
        Mesh.emitRevolvedSurface(pose, consumer, radii, depths, slopes, 0f, 1f, SPIDER_SEGMENTS,
                SPIDER_CREST_RGB, frontColors, light, overlays);
        Mesh.emitRevolvedSurface(pose, consumer, radii, depths, slopes, 0.004f, -1f, SPIDER_SEGMENTS,
                SPIDER_TROUGH_RGB, backColors, light, overlays);
    }

    // A fold seen from one side: crest to trough in colour, and the deepest part of the trough darker still.
    // depth is +1 at the bottom of a trough on the side seen and -1 at the top of a crest.
    private static int foldColor(float depth, float envelope) {
        int rgb = lerpRgb(SPIDER_CREST_RGB, SPIDER_TROUGH_RGB, 0.5f + 0.5f * depth);
        float hollow = Math.max(0f, depth) * envelope;
        float shade = 1f - SPIDER_TROUGH_SHADE * hollow * hollow;
        int r = Math.round(((rgb >> 16) & 0xFF) * shade);
        int g = Math.round(((rgb >> 8) & 0xFF) * shade);
        int b = Math.round((rgb & 0xFF) * shade);
        return (r << 16) | (g << 8) | b;
    }

    static void renderMovingJoints(PoseStack.Pose pose, VertexConsumer consumer,
                                   WooferKinematics.Pose woofer, int light, int overlay) {
        float collar = WooferKinematics.SPIDER_COLLAR_OUTER_RADIUS;
        Mesh.emitCylinderShell(pose, consumer, collar,
                woofer.spiderInnerZ() - 0.014f, woofer.spiderInnerZ() + 0.014f,
                0x35261C, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.FORMER_RADIUS, collar,
                woofer.spiderInnerZ() - 0.014f, 0x5B3B25, -1, light, overlay);
        Mesh.emitAnnulus(pose, consumer, WooferKinematics.FORMER_RADIUS, collar,
                woofer.spiderInnerZ() + 0.014f, 0x35261C, 1, light, overlay);

        Mesh.emitCircularSurface(pose, consumer,
                new float[]{WooferKinematics.CONE_THROAT_RADIUS, WooferKinematics.FORMER_RADIUS},
                new float[]{woofer.coneInnerZ() + WooferKinematics.DIAPHRAGM_THICKNESS,
                        woofer.formerFrontZ() + 0.012f},
                0x252A2E, 255, light, overlay);
    }

    private static final float[] TINSEL_ANGLES = {-62f, -118f};
    private static final int TINSEL_SEGMENTS = 8;

    static void renderTinselLeads(PoseStack.Pose pose, VertexConsumer consumer,
                                  WooferKinematics.Pose woofer, boolean weighted, int light, int overlay) {
        float inner = WooferKinematics.SPIDER_COLLAR_OUTER_RADIUS - 0.003f;
        float outer = WooferKinematics.SPIDER_OUTER_RADIUS + 0.012f;
        float startZ = woofer.spiderInnerZ() - 0.010f;
        float endZ = woofer.spiderOuterZ() - 0.012f;
        for (float degrees : TINSEL_ANGLES) {
            float a = (float) Math.toRadians(degrees);
            float cx = Mth.cos(a), sy = Mth.sin(a);
            for (int i = 0; i < TINSEL_SEGMENTS; i++) {
                float t0 = (float) i / TINSEL_SEGMENTS;
                float t1 = (float) (i + 1) / TINSEL_SEGMENTS;
                float r0 = Mth.lerp(t0, inner, outer);
                float r1 = Mth.lerp(t1, inner, outer);
                float z0 = Mth.lerp(t0, startZ, endZ) - 0.022f * Mth.sin(t0 * (float) Math.PI);
                float z1 = Mth.lerp(t1, startZ, endZ) - 0.022f * Mth.sin(t1 * (float) Math.PI);
                int ov0 = weighted ? Mesh.weightOverlay(1f - t0) : overlay;
                int ov1 = weighted ? Mesh.weightOverlay(1f - t1) : overlay;
                Mesh.emitTaperedBeam(pose, consumer, cx * r0, sy * r0, z0, 0.005f, 0.004f,
                        cx * r1, sy * r1, z1, 0.005f, 0.004f, cx, sy, TINSEL_RGB, light, ov0, ov1);
            }
        }
    }

    private record Outline(int segments, float[] x, float[] y, float[] nx, float[] ny,
                           float[] ribZ, float[] ribTilt) {}

    private static final int SURROUND_RINGS = 8;
    private static final Outline MAIN_OUTLINE = buildOutline(1, 30);
    private static final Outline ROUND_OUTLINE = buildCircularOutline(36);

    private static Outline buildCircularOutline(int segments) {
        float[] xs = new float[segments + 1];
        float[] ys = new float[segments + 1];
        float[] ribZs = new float[segments + 1];
        float[] ribTilts = new float[segments + 1];
        for (int i = 0; i <= segments; i++) {
            float a = (float) (Math.PI * 2.0 * i / segments);
            xs[i] = Mth.cos(a);
            ys[i] = Mth.sin(a);
        }
        return new Outline(segments, xs, ys, xs, ys, ribZs, ribTilts);
    }

    // The surround's texture is mapped by its rest radius, so it stays on the material as the roll moves.
    private static final float[] SURROUND_TEXTURE_RADII = surroundRestRadii();

    // Concentrate segments on the four rounded corners so five corner ribs resolve smoothly without extra quads.
    private static Outline buildOutline(int straightHalfSegments, int cornerSegments) {
        int perQuarter = straightHalfSegments + cornerSegments + straightHalfSegments;
        int total = perQuarter * 4;
        float[] xs = new float[total + 1];
        float[] ys = new float[total + 1];
        float[] nxs = new float[total + 1];
        float[] nys = new float[total + 1];
        float[] ribZs = new float[total + 1];
        float[] ribTilts = new float[total + 1];
        float straight = WooferKinematics.OUTLINE_STRAIGHT;
        float corner = 1f - straight;
        float[] normal = new float[2];
        int idx = 0;
        for (int q = 0; q < 4; q++) {
            for (int i = 0; i < straightHalfSegments; i++) {
                float frac = (float) i / straightHalfSegments;
                storeOutlinePoint(xs, ys, nxs, nys, ribZs, ribTilts, idx++, q, 1f, frac * straight, -1f, normal);
            }
            for (int i = 0; i <= cornerSegments; i++) {
                float u = (float) i / cornerSegments;
                float a = u * (float) (Math.PI * 0.5);
                storeOutlinePoint(xs, ys, nxs, nys, ribZs, ribTilts, idx++, q,
                        straight + Mth.cos(a) * corner, straight + Mth.sin(a) * corner, u, normal);
            }
            for (int i = 1; i < straightHalfSegments; i++) {
                float frac = (float) i / straightHalfSegments;
                storeOutlinePoint(xs, ys, nxs, nys, ribZs, ribTilts, idx++, q, (1f - frac) * straight, 1f, -1f, normal);
            }
        }
        xs[total] = xs[0];
        ys[total] = ys[0];
        nxs[total] = nxs[0];
        nys[total] = nys[0];
        ribZs[total] = ribZs[0];
        ribTilts[total] = ribTilts[0];
        return new Outline(total, xs, ys, nxs, nys, ribZs, ribTilts);
    }

    private static void storeOutlinePoint(float[] xs, float[] ys, float[] nxs, float[] nys,
                                          float[] ribZs, float[] ribTilts, int idx, int quarter,
                                          float x, float y, float cornerU, float[] normal) {
        for (int r = 0; r < quarter; r++) {
            float swap = x;
            x = -y;
            y = swap;
        }
        xs[idx] = x;
        ys[idx] = y;
        WooferKinematics.outlineNormal(x, y, 1f, normal);
        nxs[idx] = normal[0];
        nys[idx] = normal[1];
        if (cornerU >= 0f) {
            float env = Mth.sin(cornerU * (float) Math.PI);
            float phase = cornerU * 10.0f * (float) Math.PI;
            float wave = 0.5f * (1.0f - Mth.cos(phase));
            ribZs[idx] = -0.0085f * wave * env;
            float dWave = 5.0f * (float) Math.PI * Mth.sin(phase);
            float dEnv = (float) Math.PI * Mth.cos(cornerU * (float) Math.PI);
            float dZdu = -0.0085f * (dWave * env + wave * dEnv);
            ribTilts[idx] = Mth.clamp(dZdu / 0.20f, -0.45f, 0.45f);
        }
    }

    private static float[] surroundRestRadii() {
        WooferKinematics.Roll roll = new WooferKinematics.Roll().set(AT_REST.displacement());
        float[] radii = new float[SURROUND_RINGS + 1];
        float[] point = new float[4];
        for (int i = 0; i <= SURROUND_RINGS; i++) {
            roll.at((float) i / SURROUND_RINGS, point);
            radii[i] = point[0];
        }
        return radii;
    }

    private static final float[] CONE_RADII = {WooferKinematics.CONE_OUTER_RADIUS, WooferKinematics.CONE_THROAT_RADIUS};
    private static final float[] DUST_RADII = {WooferKinematics.CONE_THROAT_RADIUS, 0.100f, 0.068f, 0.030f, 0.0f};
    private static final float[] DUST_FRACTIONS = {0f, 0.38f, 0.72f, 0.92f, 1f};
    private static final float[] THROAT_SEAL_RADII = {WooferKinematics.CONE_THROAT_RADIUS, 0.118f};

    static void renderWooferDiaphragm(PoseStack.Pose pose, VertexConsumer consumer, Style style,
                                      WooferKinematics.Pose woofer, boolean weighted,
                                      int light, int overlay) {
        Outline outline = style.isRound() ? ROUND_OUTLINE : MAIN_OUTLINE;
        emitSurround(pose, consumer, style, outline, woofer, 0f, 1f, 0xFFFFFF, weighted, light, overlay);
        emitConeAndCap(pose, consumer, style, woofer, 0f, 1f, 0xFFFFFF, weighted, outline, light, overlay);
    }

    static void renderWooferBacking(PoseStack.Pose pose, VertexConsumer consumer, Style style,
                                    WooferKinematics.Pose woofer, boolean sealed, boolean weighted,
                                    int light, int overlay) {
        float offset = WooferKinematics.DIAPHRAGM_THICKNESS;
        Outline outline = style.isRound() ? ROUND_OUTLINE : MAIN_OUTLINE;
        emitSurround(pose, consumer, style, outline, woofer, offset, -1f, BACKING_RGB, weighted, light, overlay);
        if (!sealed) {
            emitConeAndCap(pose, consumer, style, woofer, offset, -1f, BACKING_RGB, weighted, outline, light, overlay);
        }
    }

    private static void emitSurround(PoseStack.Pose pose, VertexConsumer consumer, Style style, Outline outline,
                                     WooferKinematics.Pose woofer, float offset, float side, int rgb,
                                     boolean weighted, int light, int overlay) {
        WooferKinematics.Roll roll = new WooferKinematics.Roll().set(woofer.displacement());
        boolean round = style.isRound();
        float[] radii = new float[SURROUND_RINGS + 1];
        float[] depths = new float[SURROUND_RINGS + 1];
        float[] normalR = new float[SURROUND_RINGS + 1];
        float[] normalZ = new float[SURROUND_RINGS + 1];
        float[] ribs = round ? null : new float[SURROUND_RINGS + 1];
        int[] overlays = new int[SURROUND_RINGS + 1];
        float[] point = new float[4];
        for (int i = 0; i <= SURROUND_RINGS; i++) {
            float s = (float) i / SURROUND_RINGS;
            roll.at(s, point);
            radii[i] = point[0];
            depths[i] = point[1] + offset;
            normalR[i] = point[2] * side;
            normalZ[i] = point[3] * side;
            if (ribs != null) ribs[i] = Mth.sin(s * (float) Math.PI);
            overlays[i] = weighted
                    ? (round ? WooferKinematics.roundSurroundOverlay(s) : WooferKinematics.surroundOverlay(s))
                    : overlay;
        }
        emitOutlineRings(pose, consumer, outline, radii, SURROUND_TEXTURE_RADII, depths, normalR, normalZ,
                ribs, side, rgb, light, overlays);
    }

    private static void emitConeAndCap(PoseStack.Pose pose, VertexConsumer consumer, Style style,
                                       WooferKinematics.Pose woofer, float offset, float side, int rgb,
                                       boolean weighted, Outline outline, int light, int overlay) {
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        int coneRings = CONE_RADII.length;
        float[] depths = new float[coneRings];
        float[] normalR = new float[coneRings];
        float[] normalZ = new float[coneRings];
        int[] overlays = new int[coneRings];
        float dr = WooferKinematics.CONE_THROAT_RADIUS - WooferKinematics.CONE_OUTER_RADIUS;
        float dz = woofer.coneInnerZ() - woofer.coneOuterZ();
        float length = Mth.sqrt(dr * dr + dz * dz);
        for (int i = 0; i < coneRings; i++) {
            float t = (WooferKinematics.CONE_OUTER_RADIUS - CONE_RADII[i]) / -dr;
            depths[i] = Mth.lerp(t, woofer.coneOuterZ(), woofer.coneInnerZ()) + offset;
            normalR[i] = -dz / length * side;
            normalZ[i] = dr / length * side;
            overlays[i] = rigid;
        }
        emitOutlineRings(pose, consumer, outline, CONE_RADII, CONE_RADII, depths, normalR, normalZ,
                null, side, rgb, light, overlays);

        if (style.hasPhasePlug()) {
            float[] sealDepths = {woofer.coneInnerZ() + offset, woofer.coneInnerZ() + 0.016f + offset};
            float[] sealR = {-side, -side};
            float[] sealZ = {-0.35f * side, -0.35f * side};
            int[] sealOverlays = {rigid, rigid};
            emitOutlineRings(pose, consumer, outline, THROAT_SEAL_RADII, THROAT_SEAL_RADII, sealDepths,
                    sealR, sealZ, null, side, rgb == 0xFFFFFF ? 0x1A1C1F : rgb, light, sealOverlays);
            return;
        }

        int capRings = DUST_RADII.length;
        float[] capDepths = new float[capRings];
        int[] capOverlays = new int[capRings];
        for (int i = 0; i < capRings; i++) {
            capDepths[i] = Mth.lerp(DUST_FRACTIONS[i], woofer.coneInnerZ(), woofer.dustCenterZ()) + offset;
            capOverlays[i] = rigid;
        }
        float[] capR = new float[capRings];
        float[] capZ = new float[capRings];
        smoothProfileNormals(DUST_RADII, capDepths, side, capR, capZ);
        emitOutlineRings(pose, consumer, outline, DUST_RADII, DUST_RADII, capDepths, capR, capZ,
                null, side, rgb, light, capOverlays);
    }

    // Each point's normal averages its two neighbouring bands, so one surface shades smoothly across its rings.
    private static void smoothProfileNormals(float[] radii, float[] depths, float side, float[] outR, float[] outZ) {
        int last = radii.length - 1;
        for (int i = 0; i <= last; i++) {
            int a = Math.max(0, i - 1), b = Math.min(last, i + 1);
            float dr = radii[b] - radii[a], dz = depths[b] - depths[a];
            float length = Mth.sqrt(dr * dr + dz * dz);
            if (radii[i] <= 1e-6f || length < 1e-6f) {
                outR[i] = 0f;
                outZ[i] = -side;
                continue;
            }
            outR[i] = -dz / length * side;
            outZ[i] = dr / length * side;
        }
    }

    private static void emitOutlineRings(PoseStack.Pose pose, VertexConsumer consumer, Outline outline,
                                         float[] radii, float[] textureRadii, float[] depths,
                                         float[] normalR, float[] normalZ, float[] ribs, float side,
                                         int rgb, int light, int[] overlays) {
        Vector3f normal = new Vector3f();
        for (int ring = 0; ring < radii.length - 1; ring++) {
            int step = outlineBandWinds(outline, radii, depths, normalR, normalZ, ribs, ring) ? 1 : 0;
            for (int segment = 0; segment < outline.segments(); segment++) {
                int first = segment + 1 - step, last = segment + step;
                outlineVertex(pose, consumer, normal, outline, first, ring, radii, textureRadii, depths,
                        normalR, normalZ, ribs, side, rgb, light, overlays);
                outlineVertex(pose, consumer, normal, outline, first, ring + 1, radii, textureRadii, depths,
                        normalR, normalZ, ribs, side, rgb, light, overlays);
                outlineVertex(pose, consumer, normal, outline, last, ring + 1, radii, textureRadii, depths,
                        normalR, normalZ, ribs, side, rgb, light, overlays);
                outlineVertex(pose, consumer, normal, outline, last, ring, radii, textureRadii, depths,
                        normalR, normalZ, ribs, side, rgb, light, overlays);
            }
        }
    }

    // A band turns one way all round its outline, so its first quad decides the winding for all of it.
    private static boolean outlineBandWinds(Outline outline, float[] radii, float[] depths, float[] normalR,
                                            float[] normalZ, float[] ribs, int ring) {
        float r0 = radii[ring], r1 = radii[ring + 1];
        float rib0 = ribs == null ? 0f : ribs[ring], rib1 = ribs == null ? 0f : ribs[ring + 1];
        float[] x = outline.x(), y = outline.y(), rz = outline.ribZ();
        float nr = normalR[ring] + normalR[ring + 1];
        return Mesh.windsWith(
                x[0] * r0, y[0] * r0, depths[ring] + rz[0] * rib0,
                x[0] * r1, y[0] * r1, depths[ring + 1] + rz[0] * rib1,
                x[1] * r1, y[1] * r1, depths[ring + 1] + rz[1] * rib1,
                x[1] * r0, y[1] * r0, depths[ring] + rz[1] * rib0,
                outline.nx()[0] * nr, outline.ny()[0] * nr, normalZ[ring] + normalZ[ring + 1]);
    }

    private static void outlineVertex(PoseStack.Pose pose, VertexConsumer consumer, Vector3f normal, Outline outline,
                                      int point, int ring, float[] radii, float[] textureRadii, float[] depths,
                                      float[] normalR, float[] normalZ, float[] ribs, float side, int rgb,
                                      int light, int[] overlays) {
        float r = radii[ring];
        float ox = outline.x()[point], oy = outline.y()[point];
        float z = depths[ring] + (ribs == null ? 0f : outline.ribZ()[point] * ribs[ring]);
        float t = textureRadius(textureRadii[ring]);
        float onx = outline.nx()[point], ony = outline.ny()[point];
        float nx = onx * normalR[ring];
        float ny = ony * normalR[ring];
        float nz = normalZ[ring];
        if (ribs != null && outline.ribTilt()[point] != 0f) {
            float tilt = outline.ribTilt()[point] * ribs[ring] * side;
            nx += -ony * tilt;
            ny += onx * tilt;
            float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1e-6f) {
                nx /= len;
                ny /= len;
                nz /= len;
            }
        }
        pose.transformNormal(nx, ny, nz, normal);
        Mesh.addTintedVertex(consumer, pose, ox * r, oy * r, z, 0.5f + ox * t, 0.5f - oy * t, rgb, 255,
                normal.x(), normal.y(), normal.z(), light, overlays[ring]);
    }

    private static float textureRadius(float radius) {
        float throat = WooferKinematics.CONE_THROAT_RADIUS;
        if (radius <= throat) {
            return radius / throat * 0.145f;
        }
        float coneOuter = WooferKinematics.CONE_OUTER_RADIUS;
        if (radius <= coneOuter) {
            return 0.145f + (radius - throat) / (coneOuter - throat) * 0.215f;
        }
        return 0.360f + (radius - coneOuter) / (WooferKinematics.SURROUND_OUTER_HALF - coneOuter) * 0.105f;
    }

    private static void emitPaperAssembly(PoseStack.Pose pose, VertexConsumer consumer, WooferKinematics.Pose woofer,
                                          boolean interior, boolean weighted, int light, int overlay) {
        renderPaperDiaphragm(pose, consumer, woofer, 0f, 1f, false, weighted, light, overlay);
        renderPaperDiaphragm(pose, consumer, woofer, WooferKinematics.DIAPHRAGM_THICKNESS, -1f, true, weighted,
                light, overlay);
        if (!interior) return;
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        renderSpider(pose, consumer, woofer, weighted, light, overlay);
        renderMovingJoints(pose, consumer, woofer, light, rigid);
        renderTinselLeads(pose, consumer, woofer, weighted, light, overlay);
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.FORMER_RADIUS, woofer.formerFrontZ(),
                woofer.formerBackZ(), 0x22262B, light, rigid);
        Mesh.emitCylinderShell(pose, consumer, WooferKinematics.COIL_RADIUS, woofer.coilFrontZ(),
                woofer.coilBackZ(), 0xC96E30, light, rigid);
    }

    static void renderAluminumMountingRing(PoseStack.Pose pose, VertexConsumer consumer, float z,
                                                   float flangeBackZ, int light, int overlay) {
        int segments = 36;
        float back = flangeBackZ + RING_SEAT;
        float outerR = WooferKinematics.FLANGE_OUTER_HALF;
        float innerR = WooferKinematics.FRAME_OPENING_HALF;
        Vector3f n0 = new Vector3f(), n1 = new Vector3f();
        for (int i = 0; i < segments; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segments);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            Mesh.emitQuad(pose, consumer,
                    c1 * innerR, s1 * innerR, z, c1 * outerR, s1 * outerR, z,
                    c0 * outerR, s0 * outerR, z, c0 * innerR, s0 * innerR, z,
                    0xB2B8C0, 255, 0, 0, -1, light, overlay);
            pose.transformNormal(c0, s0, 0f, n0);
            pose.transformNormal(c1, s1, 0f, n1);
            Mesh.addTintedVertex(consumer, pose, c1 * outerR, s1 * outerR, z, 0, 0, 0x949BA4, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * outerR, s1 * outerR, back, 0, 1, 0x949BA4, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * outerR, s0 * outerR, back, 1, 1, 0x949BA4, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * outerR, s0 * outerR, z, 1, 0, 0x949BA4, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            pose.transformNormal(-c0, -s0, 0f, n0);
            pose.transformNormal(-c1, -s1, 0f, n1);
            Mesh.addTintedVertex(consumer, pose, c0 * innerR, s0 * innerR, z, 0, 0, 0x202328, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c0 * innerR, s0 * innerR, back, 0, 1, 0x202328, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * innerR, s1 * innerR, back, 1, 1, 0x202328, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, c1 * innerR, s1 * innerR, z, 1, 0, 0x202328, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
        }
        for (int i = 0; i < 8; i++) {
            float angle = (float) (Math.PI * 2.0 * (i + 0.5) / 8.0);
            float sx = Mth.cos(angle) * 0.456f, sy = Mth.sin(angle) * 0.456f;
            Mesh.emitOffsetDisc(pose, consumer, sx, sy, 0.015f, z - 0.004f, 0x363B42, -1, light, overlay);
        }
    }

    private static void renderPaperDiaphragm(PoseStack.Pose pose, VertexConsumer consumer,
                                             WooferKinematics.Pose woofer, float offset, float side,
                                             boolean backing, boolean weighted,
                                             int light, int overlay) {
        int surroundRings = 8;
        WooferKinematics.Roll roll = new WooferKinematics.Roll().set(woofer.displacement());
        float[] sR = new float[surroundRings + 1];
        float[] sZ = new float[surroundRings + 1];
        float[] sSlopes = new float[surroundRings + 1];
        int[] sColors = new int[surroundRings + 1];
        int[] sOverlays = new int[surroundRings + 1];
        float[] pt = new float[4];
        for (int i = 0; i <= surroundRings; i++) {
            int idx = backing ? surroundRings - i : i;
            float s = (float) idx / surroundRings;
            roll.at(s, pt);
            sR[i] = pt[0];
            sZ[i] = pt[1] + offset;
            sSlopes[i] = Math.abs(pt[3]) > 1e-5f ? -pt[2] / pt[3] : 0f;
            sColors[i] = backing ? 0x15171A : ((idx & 1) == 0 ? 0x1A1C1F : 0x24272B);
            sOverlays[i] = weighted ? WooferKinematics.roundSurroundOverlay(s) : overlay;
        }
        Mesh.emitRevolvedSurface(pose, consumer, sR, sZ, sSlopes, 0f, side, 32, 0x1A1C1F, sColors, light, sOverlays);

        float[] cR = backing
                ? new float[]{WooferKinematics.CONE_THROAT_RADIUS,
                (WooferKinematics.CONE_OUTER_RADIUS + WooferKinematics.CONE_THROAT_RADIUS) * 0.5f,
                WooferKinematics.CONE_OUTER_RADIUS}
                : new float[]{WooferKinematics.CONE_OUTER_RADIUS,
                (WooferKinematics.CONE_OUTER_RADIUS + WooferKinematics.CONE_THROAT_RADIUS) * 0.5f,
                WooferKinematics.CONE_THROAT_RADIUS};
        float[] cZ = backing
                ? new float[]{woofer.coneInnerZ() + offset,
                Mth.lerp(0.5f, woofer.coneOuterZ(), woofer.coneInnerZ()) + offset,
                woofer.coneOuterZ() + offset}
                : new float[]{woofer.coneOuterZ() + offset,
                Mth.lerp(0.5f, woofer.coneOuterZ(), woofer.coneInnerZ()) + offset,
                woofer.coneInnerZ() + offset};
        float dr = WooferKinematics.CONE_THROAT_RADIUS - WooferKinematics.CONE_OUTER_RADIUS;
        float dz = woofer.coneInnerZ() - woofer.coneOuterZ();
        float coneSlope = dz / dr;
        float[] cSlopes = {coneSlope, coneSlope, coneSlope};
        int[] cColors = backing
                ? new int[]{0x15171A, 0x15171A, 0x15171A}
                : new int[]{0xE5D9BF, 0xDDD0B4, 0xCFC1A1};
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        int[] cOverlays = {rigid, rigid, rigid};
        Mesh.emitRevolvedSurface(pose, consumer, cR, cZ, cSlopes, 0f, side, 32, 0xE5D9BF, cColors, light, cOverlays);

        float[] dR = backing
                ? new float[]{0.0f, 0.030f, 0.068f, 0.100f, WooferKinematics.CONE_THROAT_RADIUS}
                : new float[]{WooferKinematics.CONE_THROAT_RADIUS, 0.100f, 0.068f, 0.030f, 0.0f};
        float[] dFracs = backing ? new float[]{1f, 0.92f, 0.72f, 0.38f, 0f} : new float[]{0f, 0.38f, 0.72f, 0.92f, 1f};
        float[] dZ = new float[dR.length];
        float[] dSlopes = new float[dR.length];
        int[] dColors = new int[dR.length];
        int[] dOverlays = new int[dR.length];
        for (int i = 0; i < dR.length; i++) {
            dZ[i] = Mth.lerp(dFracs[i], woofer.coneInnerZ(), woofer.dustCenterZ()) + offset;
            dColors[i] = backing ? 0x15171A : (i == 0 ? 0x16181B : 0x22252A);
            dOverlays[i] = rigid;
        }
        for (int i = 0; i < dR.length; i++) {
            int a = Math.max(0, i - 1), b = Math.min(dR.length - 1, i + 1);
            float ddr = dR[b] - dR[a];
            dSlopes[i] = (dR[i] <= 1e-6f || Math.abs(ddr) < 1e-6f) ? 0f : (dZ[b] - dZ[a]) / ddr;
        }
        Mesh.emitRevolvedSurface(pose, consumer, dR, dZ, dSlopes, 0f, side, 32, 0x1D1F23, dColors, light, dOverlays);
    }

    enum Part {
        PASSIVE_RADIATOR(CabinetRenderer::emitPassiveAssembly),
        BOLLARD_DRIVER(BollardTrim::emitDriver),
        MINI_RADIATOR(PortableMiniTrim::emitRadiator);

        private final MovingPart emitter;

        Part(MovingPart emitter) {
            this.emitter = emitter;
        }
    }

    interface MovingPart {
        void emit(PoseStack.Pose pose, VertexConsumer consumer, WooferKinematics.Pose woofer, boolean weighted,
                  boolean interior, int light, int overlay);
    }

    // One emitter per part, so the part names its geometry; its size and place are the pose.
    private record PartKey(Part part, boolean interior, int overlay) {}

    static void renderMovingPart(Part part, boolean interior, float excursion,
                                 PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        PartKey key = new PartKey(part, interior, overlay);
        StaticMesh.shared().renderDisplaced(key, PackedLight.whole(light), WooferKinematics.displacement(excursion),
                poseStack, sink, key, WooferRenderer::partAtRest, WooferRenderer::partMoving);
    }

    private static void partAtRest(PoseStack scratch, GeometrySink sink, PartKey key, int light) {
        sink.emit(SoundstageRenderTypes.spider(TextureAtlas.LOCATION_BLOCKS), AtlasSprites.white((pose, consumer) ->
                key.part().emitter.emit(pose, consumer, AT_REST, true, key.interior(), light, key.overlay())));
    }

    private static void partMoving(PoseStack scratch, GeometrySink sink, PartKey key, int light, float displacement) {
        WooferKinematics.Pose woofer = WooferKinematics.atDisplacement(displacement);
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                key.part().emitter.emit(pose, consumer, woofer, false, key.interior(), light, key.overlay())));
    }

    static void emitRoundSurround(PoseStack.Pose pose, VertexConsumer consumer, WooferKinematics.Pose woofer,
                                  float offset, float side, int rgb, boolean weighted, int light, int overlay) {
        emitSurround(pose, consumer, Style.ROUND_MID, ROUND_OUTLINE, woofer, offset, side, rgb, weighted, light,
                overlay);
    }
}
