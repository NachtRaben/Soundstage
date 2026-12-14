package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.client.render.SpeakerMounts.BracketKey;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

final class PaHornTrim implements CabinetTrim {
    static final PaHornTrim INSTANCE = new PaHornTrim();

    private PaHornTrim() {}

    static final float PA_HORN_CX = 8.0f;
    static final float PA_HORN_CY = 8.2f;
    static final float PA_RIB_THICKNESS = 0.28f;
    static final float[] PA_BELL_Z = {9.40f, 7.40f, 5.00f, 2.60f, 1.60f};
    static final float[] PA_OUTER_W = {1.75f, 2.45f, 3.70f, 5.35f, 6.20f};
    static final float[] PA_OUTER_H = {1.55f, 2.00f, 2.75f, 3.65f, 4.20f};
    static final float[] PA_INNER_W = {1.54f, 2.22f, 3.44f, 5.06f, 5.90f};
    static final float[] PA_INNER_H = {1.34f, 1.77f, 2.49f, 3.36f, 3.90f};
    static final int[] PA_INNER_RGB = {0x111316, 0x22262C, 0x464C54, 0x606770, 0x7A828C};

    static void renderPaHornStatic(SpeakerFinish finish, GeometrySink sink, int light, int overlay) {
        boolean clear = finish.isTransparent();
        int rawCol = finish.casingBlock().defaultMapColor().col;
        int bellRgb = rawCol == 0 ? 0xB8C0C8 : rawCol;
        float cx = PA_HORN_CX, cy = PA_HORN_CY;

        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            emitRevolvedProfileZ(pose, c, cx, cy,
                    new float[]{13.80f, 13.72f, 13.52f, 13.20f, 9.40f, 9.40f},
                    new float[]{0.00f, 1.15f, 1.88f, 2.25f, 2.25f, 1.50f},
                    new int[]{0x585E68, 0x545B64, 0x4E555E, 0x464C54, 0x3D434B, 0x2B3037}, 255, false,
                    light, overlay);
            for (float fz0 : new float[]{10.35f, 11.20f, 12.05f}) {
                float fz1 = fz0 + 0.32f;
                emitRevolvedProfileZ(pose, c, cx, cy,
                        new float[]{fz1, fz1, fz0, fz0},
                        new float[]{2.25f, 2.50f, 2.50f, 2.25f},
                        new int[]{0x5C636D, 0x676F7A, 0x525861, 0x3E434B}, 255, false, light, overlay);
            }
            emitVerifiedBoxUnits(pose, c, cx - 1.85f, cy - 1.65f, 9.41f, cx + 1.85f, cy + 1.65f, 9.54f,
                    0x2B3037, light, overlay);
            emitVerifiedBoxUnits(pose, c, 5.70f, cy - 0.56f, 9.54f, 10.30f, cy + 0.56f, 10.06f,
                    0x2A2E35, light, overlay);

            float bx0 = 6.55f, bx1 = 9.45f, by0 = 4.45f, by1 = 6.45f, bz0 = 10.60f, bz1 = 13.10f;
            emitVerifiedBoxUnits(pose, c, bx0, by0, bz0, bx1, by1, bz1, 0x3B4149, light, overlay);
            emitVerifiedBoxUnits(pose, c, bx0 - 0.12f, by0 - 0.12f, bz1 - 0.02f,
                    bx1 + 0.12f, by1 + 0.12f, bz1 + 0.16f, 0x252930, light, overlay);
            for (float sx : new float[]{bx0 + 0.12f, bx1 - 0.12f}) {
                for (float sy : new float[]{by0 + 0.12f, by1 - 0.12f}) {
                    emitVerifiedDisc(pose, c, CabinetRenderer.at(sx), CabinetRenderer.at(sy),
                            0.11f / 16f, CabinetRenderer.at(bz1 + 0.17f), 0x828B96, 1f, light, overlay);
                }
            }
            float dialX = CabinetRenderer.at(cx), dialY = CabinetRenderer.at(5.55f);
            float dialZ0 = CabinetRenderer.at(bz1 + 0.16f), dialZ1 = CabinetRenderer.at(bz1 + 0.38f);
            emitVerifiedCylinderShell(pose, c, dialX, dialY, 0.46f / 16f, dialZ0, dialZ1,
                    0x1A1D22, light, overlay);
            emitVerifiedDisc(pose, c, dialX, dialY, 0.46f / 16f, dialZ1, 0x2A3038, 1f, light, overlay);
            Mesh.emitQuad(pose, c,
                    dialX - 0.05f / 16f, dialY, dialZ1 + 0.001f,
                    dialX + 0.05f / 16f, dialY, dialZ1 + 0.001f,
                    dialX + 0.05f / 16f, dialY + 0.36f / 16f, dialZ1 + 0.001f,
                    dialX - 0.05f / 16f, dialY + 0.36f / 16f, dialZ1 + 0.001f,
                    0xEEF2F6, 255, 0f, 0f, 1f, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - 0.38f, by0 - 0.36f, 11.45f, cx + 0.38f, by0 + 0.02f, 12.21f,
                    0x2C3138, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - 0.26f, by0 - 0.72f, 11.57f, cx + 0.26f, by0 - 0.36f, 12.09f,
                    0x1A1D21, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - 0.15f, by0 - 1.15f, 11.68f, cx + 0.15f, by0 - 0.72f, 11.98f,
                    0x101215, light, overlay);

            int lipRgb = clear ? 0x2A2D32 : 0x949CA6;
            float lipOutW = 6.28f, lipOutH = 4.28f;
            float lipInW = 5.90f, lipInH = 3.90f;
            float lipZ0 = 1.38f, lipZ1 = 1.62f;
            emitVerifiedBoxUnits(pose, c, cx - lipOutW, cy + lipInH, lipZ0, cx + lipOutW, cy + lipOutH, lipZ1,
                    lipRgb, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - lipOutW, cy - lipOutH, lipZ0, cx + lipOutW, cy - lipInH, lipZ1,
                    lipRgb, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - lipOutW, cy - lipInH, lipZ0, cx - lipInW, cy + lipInH, lipZ1,
                    lipRgb, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx + lipInW, cy - lipInH, lipZ0, cx + lipOutW, cy + lipInH, lipZ1,
                    lipRgb, light, overlay);

            emitUnitQuadAutoNormal(pose, c,
                    cx - PA_INNER_W[0], cy - PA_INNER_H[0], PA_BELL_Z[0], 0x111316,
                    cx - PA_INNER_W[0], cy + PA_INNER_H[0], PA_BELL_Z[0], 0x111316,
                    cx + PA_INNER_W[0], cy + PA_INNER_H[0], PA_BELL_Z[0], 0x111316,
                    cx + PA_INNER_W[0], cy - PA_INNER_H[0], PA_BELL_Z[0], 0x111316,
                    255, light, overlay);

            if (!clear) {
                for (int s = 0; s < PA_BELL_Z.length - 1; s++) {
                    float zB = PA_BELL_Z[s], zF = PA_BELL_Z[s + 1];
                    emitPaHornBellSection(pose, c, cx, cy, zB, zF,
                            PA_OUTER_W[s], PA_OUTER_H[s], PA_OUTER_W[s + 1], PA_OUTER_H[s + 1],
                            PA_OUTER_W[s], PA_OUTER_H[s], PA_OUTER_W[s + 1], PA_OUTER_H[s + 1],
                            true, bellRgb, bellRgb, 255, light, overlay);
                    emitPaHornBellSection(pose, c, cx, cy, zB, zF,
                            PA_INNER_W[s], PA_INNER_H[s], PA_INNER_W[s + 1], PA_INNER_H[s + 1],
                            PA_INNER_W[s], PA_INNER_H[s], PA_INNER_W[s + 1], PA_INNER_H[s + 1],
                            false, PA_INNER_RGB[s], PA_INNER_RGB[s + 1], 255, light, overlay);
                }
            } else {
                for (int s = 0; s < PA_BELL_Z.length - 1; s++) {
                    float zB = PA_BELL_Z[s], zF = PA_BELL_Z[s + 1];
                    for (int sx : new int[]{-1, 1}) {
                        for (int sy : new int[]{-1, 1}) {
                            emitPaHornCornerRib(pose, c, cx, cy, sx, sy, zB, zF,
                                    PA_OUTER_W[s], PA_OUTER_H[s], PA_OUTER_W[s + 1], PA_OUTER_H[s + 1],
                                    PA_RIB_THICKNESS, 0x2A2D32, light, overlay);
                        }
                    }
                }
            }

            emitVerifiedDisc(pose, c, CabinetRenderer.at(cx), CabinetRenderer.at(cy),
                    0.90f / 16f, CabinetRenderer.at(8.80f), 0x22262C, 1f, light, overlay);
            emitRevolvedProfileZ(pose, c, cx, cy,
                    new float[]{8.80f, 6.80f, 5.60f, 5.20f, 4.40f, 3.60f, 3.20f, 3.06f, 3.00f},
                    new float[]{0.90f, 1.02f, 1.45f, 1.65f, 1.25f, 0.80f, 0.55f, 0.32f, 0.00f},
                    new int[]{0x22262C, 0x282C33, 0x2E333B, 0x30353D,
                            0x363C45, 0x414852, 0x4B525C, 0x4B525C, 0x4B525C},
                    255, true, light, overlay);

            float vaneOuter = clear ? 2.36f : 2.10f;
            emitVerifiedBoxUnits(pose, c, cx - 0.09f, cy + 1.05f, 6.02f, cx + 0.09f, cy + vaneOuter, 6.38f,
                    0x262A31, light, overlay);
            emitVerifiedBoxUnits(pose, c, cx - 0.09f, cy - vaneOuter, 6.02f, cx + 0.09f, cy - 1.05f, 6.38f,
                    0x262A31, light, overlay);
        }));
    }

    static final CabinetRenderer.ClearShell CLEAR_SHELL = (pose, c, rgb, alpha, light, overlay) -> {
        for (int s = 0; s < PA_BELL_Z.length - 1; s++) {
            emitPaHornBellSection(pose, c, PA_HORN_CX, PA_HORN_CY,
                    PA_BELL_Z[s], PA_BELL_Z[s + 1],
                    PA_OUTER_W[s], PA_OUTER_H[s], PA_OUTER_W[s + 1], PA_OUTER_H[s + 1],
                    PA_OUTER_W[s] - PA_RIB_THICKNESS, PA_OUTER_H[s] - PA_RIB_THICKNESS,
                    PA_OUTER_W[s + 1] - PA_RIB_THICKNESS, PA_OUTER_H[s + 1] - PA_RIB_THICKNESS,
                    true, rgb, rgb, alpha, light, overlay);
        }
    };

    static void emitPaHornBellSection(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                              float zB, float zF, float wB, float hB, float wF, float hF,
                                              float spanWB, float spanHB, float spanWF, float spanHF,
                                              boolean outward, int rgbB, int rgbF, int alpha,
                                              int light, int overlay) {
        if (outward) {
            emitUnitQuadAutoNormal(pose, c,
                    cx + wF, cy - spanHF, zF, rgbF,
                    cx + wF, cy + spanHF, zF, rgbF,
                    cx + wB, cy + spanHB, zB, rgbB,
                    cx + wB, cy - spanHB, zB, rgbB, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - wB, cy - spanHB, zB, rgbB,
                    cx - wB, cy + spanHB, zB, rgbB,
                    cx - wF, cy + spanHF, zF, rgbF,
                    cx - wF, cy - spanHF, zF, rgbF, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - spanWB, cy + hB, zB, rgbB,
                    cx + spanWB, cy + hB, zB, rgbB,
                    cx + spanWF, cy + hF, zF, rgbF,
                    cx - spanWF, cy + hF, zF, rgbF, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - spanWF, cy - hF, zF, rgbF,
                    cx + spanWF, cy - hF, zF, rgbF,
                    cx + spanWB, cy - hB, zB, rgbB,
                    cx - spanWB, cy - hB, zB, rgbB, alpha, light, overlay);
        } else {
            emitUnitQuadAutoNormal(pose, c,
                    cx + wB, cy - spanHB, zB, rgbB,
                    cx + wB, cy + spanHB, zB, rgbB,
                    cx + wF, cy + spanHF, zF, rgbF,
                    cx + wF, cy - spanHF, zF, rgbF, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - wF, cy - spanHF, zF, rgbF,
                    cx - wF, cy + spanHF, zF, rgbF,
                    cx - wB, cy + spanHB, zB, rgbB,
                    cx - wB, cy - spanHB, zB, rgbB, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - spanWF, cy + hF, zF, rgbF,
                    cx + spanWF, cy + hF, zF, rgbF,
                    cx + spanWB, cy + hB, zB, rgbB,
                    cx - spanWB, cy + hB, zB, rgbB, alpha, light, overlay);
            emitUnitQuadAutoNormal(pose, c,
                    cx - spanWB, cy - hB, zB, rgbB,
                    cx + spanWB, cy - hB, zB, rgbB,
                    cx + spanWF, cy - hF, zF, rgbF,
                    cx - spanWF, cy - hF, zF, rgbF, alpha, light, overlay);
        }
    }

    static void emitPaHornCornerRib(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                            int sx, int sy, float zB, float zF, float wB, float hB,
                                            float wF, float hF, float rib, int rgb, int light, int overlay) {
        float ax0 = sx > 0 ? cx + wB - rib : cx - wB;
        float ax1 = sx > 0 ? cx + wB : cx - wB + rib;
        float ay0 = sy > 0 ? cy + hB - rib : cy - hB;
        float ay1 = sy > 0 ? cy + hB : cy - hB + rib;
        float bx0 = sx > 0 ? cx + wF - rib : cx - wF;
        float bx1 = sx > 0 ? cx + wF : cx - wF + rib;
        float by0 = sy > 0 ? cy + hF - rib : cy - hF;
        float by1 = sy > 0 ? cy + hF : cy - hF + rib;
        emitUnitQuadAutoNormal(pose, c, bx1, by0, zF, rgb, bx1, by1, zF, rgb, ax1, ay1, zB, rgb, ax1, ay0, zB, rgb,
                255, light, overlay);
        emitUnitQuadAutoNormal(pose, c, ax0, ay0, zB, rgb, ax0, ay1, zB, rgb, bx0, by1, zF, rgb, bx0, by0, zF, rgb,
                255, light, overlay);
        emitUnitQuadAutoNormal(pose, c, ax0, ay1, zB, rgb, ax1, ay1, zB, rgb, bx1, by1, zF, rgb, bx0, by1, zF, rgb,
                255, light, overlay);
        emitUnitQuadAutoNormal(pose, c, bx0, by0, zF, rgb, bx1, by0, zF, rgb, ax1, ay0, zB, rgb, ax0, ay0, zB, rgb,
                255, light, overlay);
    }

    static void emitUnitQuadAutoNormal(PoseStack.Pose pose, VertexConsumer c,
                                               float x0, float y0, float z0, int rgb0,
                                               float x1, float y1, float z1, int rgb1,
                                               float x2, float y2, float z2, int rgb2,
                                               float x3, float y3, float z3, int rgb3,
                                               int alpha, int light, int overlay) {
        float ux0 = CabinetRenderer.at(x0), uy0 = CabinetRenderer.at(y0), uz0 = CabinetRenderer.at(z0);
        float ux1 = CabinetRenderer.at(x1), uy1 = CabinetRenderer.at(y1), uz1 = CabinetRenderer.at(z1);
        float ux2 = CabinetRenderer.at(x2), uy2 = CabinetRenderer.at(y2), uz2 = CabinetRenderer.at(z2);
        float ux3 = CabinetRenderer.at(x3), uy3 = CabinetRenderer.at(y3), uz3 = CabinetRenderer.at(z3);
        float ax = ux1 - ux0, ay = uy1 - uy0, az = uz1 - uz0;
        float bx = ux2 - ux0, by = uy2 - uy0, bz = uz2 - uz0;
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return;
        Vector3f n = pose.transformNormal(nx / len, ny / len, nz / len, new Vector3f());
        float tnx = n.x(), tny = n.y(), tnz = n.z();
        Mesh.addTintedVertex(c, pose, ux0, uy0, uz0, 0f, 1f, rgb0, alpha, tnx, tny, tnz, light, overlay);
        Mesh.addTintedVertex(c, pose, ux1, uy1, uz1, 0f, 0f, rgb1, alpha, tnx, tny, tnz, light, overlay);
        Mesh.addTintedVertex(c, pose, ux2, uy2, uz2, 1f, 0f, rgb2, alpha, tnx, tny, tnz, light, overlay);
        Mesh.addTintedVertex(c, pose, ux3, uy3, uz3, 1f, 1f, rgb3, alpha, tnx, tny, tnz, light, overlay);
    }

    static void emitVerifiedBoxUnits(PoseStack.Pose pose, VertexConsumer c, float x0, float y0, float z0,
                                             float x1, float y1, float z1, int rgb, int light, int overlay) {
        float ux0 = CabinetRenderer.at(x0), uy0 = CabinetRenderer.at(y0), uz0 = CabinetRenderer.at(z0);
        float ux1 = CabinetRenderer.at(x1), uy1 = CabinetRenderer.at(y1), uz1 = CabinetRenderer.at(z1);
        Mesh.emitQuad(pose, c, ux0, uy0, uz0, ux0, uy1, uz0, ux1, uy1, uz0, ux1, uy0, uz0,
                rgb, 255, 0f, 0f, -1f, light, overlay);
        Mesh.emitQuad(pose, c, ux0, uy0, uz1, ux1, uy0, uz1, ux1, uy1, uz1, ux0, uy1, uz1,
                rgb, 255, 0f, 0f, 1f, light, overlay);
        Mesh.emitQuad(pose, c, ux0, uy0, uz0, ux0, uy0, uz1, ux0, uy1, uz1, ux0, uy1, uz0,
                rgb, 255, -1f, 0f, 0f, light, overlay);
        Mesh.emitQuad(pose, c, ux1, uy0, uz1, ux1, uy0, uz0, ux1, uy1, uz0, ux1, uy1, uz1,
                rgb, 255, 1f, 0f, 0f, light, overlay);
        Mesh.emitQuad(pose, c, ux0, uy1, uz1, ux1, uy1, uz1, ux1, uy1, uz0, ux0, uy1, uz0,
                rgb, 255, 0f, 1f, 0f, light, overlay);
        Mesh.emitQuad(pose, c, ux0, uy0, uz0, ux1, uy0, uz0, ux1, uy0, uz1, ux0, uy0, uz1,
                rgb, 255, 0f, -1f, 0f, light, overlay);
    }

    static void emitVerifiedCylinderShell(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                                  float radius, float zFront, float zBack, int rgb,
                                                  int light, int overlay) {
        int segs = 24;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segs);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            float mid = (a0 + a1) * 0.5f;
            Mesh.emitQuad(pose, c,
                    cx + c0 * radius, cy + s0 * radius, zBack,
                    cx + c0 * radius, cy + s0 * radius, zFront,
                    cx + c1 * radius, cy + s1 * radius, zFront,
                    cx + c1 * radius, cy + s1 * radius, zBack,
                    rgb, 255, Mth.cos(mid), Mth.sin(mid), 0f, light, overlay);
        }
    }

    static void emitVerifiedDisc(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                         float radius, float z, int rgb, float normalZ, int light, int overlay) {
        int segs = 24;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (Math.PI * 2.0 * i / segs);
            float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
            float x0 = cx + Mth.cos(a0) * radius, y0 = cy + Mth.sin(a0) * radius;
            float x1 = cx + Mth.cos(a1) * radius, y1 = cy + Mth.sin(a1) * radius;
            if (normalZ >= 0f) {
                Mesh.emitQuad(pose, c, cx, cy, z, x0, y0, z, x1, y1, z, cx, cy, z,
                        rgb, 255, 0f, 0f, normalZ, light, overlay);
            } else {
                Mesh.emitQuad(pose, c, cx, cy, z, x1, y1, z, x0, y0, z, cx, cy, z,
                        rgb, 255, 0f, 0f, normalZ, light, overlay);
            }
        }
    }

    static void emitRevolvedProfileZ(PoseStack.Pose pose, VertexConsumer c, float cx, float cy,
                                             float[] zs, float[] rs, int[] rgbs, int alpha,
                                             boolean smooth, int light, int overlay) {
        int segs = 24;
        int n = zs.length;
        float[] ringNr = new float[n];
        float[] ringNz = new float[n];
        if (smooth) {
            for (int k = 0; k < n; k++) {
                int a = Math.max(0, k - 1);
                int b = Math.min(n - 1, k + 1);
                float dz = zs[b] - zs[a];
                float dr = rs[b] - rs[a];
                float len = Mth.sqrt(dr * dr + dz * dz);
                if (len < 1e-6f) {
                    ringNr[k] = 1f;
                    ringNz[k] = 0f;
                } else {
                    ringNr[k] = -dz / len;
                    ringNz[k] = dr / len;
                }
            }
        }
        float xC = CabinetRenderer.at(cx), yC = CabinetRenderer.at(cy);
        Vector3f n0 = new Vector3f(), n1 = new Vector3f(), n2 = new Vector3f(), n3 = new Vector3f();
        for (int k = 0; k < n - 1; k++) {
            float z0 = CabinetRenderer.at(zs[k]), z1 = CabinetRenderer.at(zs[k + 1]);
            float r0 = rs[k] / 16f, r1 = rs[k + 1] / 16f;
            float nr0, nz0, nr1, nz1;
            if (smooth) {
                nr0 = ringNr[k];
                nz0 = ringNz[k];
                nr1 = ringNr[k + 1];
                nz1 = ringNz[k + 1];
            } else {
                float dz = zs[k + 1] - zs[k];
                float dr = rs[k + 1] - rs[k];
                float len = Mth.sqrt(dr * dr + dz * dz);
                if (len < 1e-6f) continue;
                nr0 = nr1 = -dz / len;
                nz0 = nz1 = dr / len;
            }
            int col0 = rgbs[k], col1 = rgbs[k + 1];
            for (int i = 0; i < segs; i++) {
                float a0 = (float) (Math.PI * 2.0 * i / segs);
                float a1 = (float) (Math.PI * 2.0 * (i + 1) / segs);
                float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
                float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
                pose.transformNormal(c0 * nr0, s0 * nr0, nz0, n0);
                pose.transformNormal(c0 * nr1, s0 * nr1, nz1, n1);
                pose.transformNormal(c1 * nr1, s1 * nr1, nz1, n2);
                pose.transformNormal(c1 * nr0, s1 * nr0, nz0, n3);
                Mesh.addTintedVertex(c, pose, xC + c0 * r0, yC + s0 * r0, z0, 0, 1, col0, alpha,
                        n0.x(), n0.y(), n0.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, xC + c0 * r1, yC + s0 * r1, z1, 0, 0, col1, alpha,
                        n1.x(), n1.y(), n1.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, xC + c1 * r1, yC + s1 * r1, z1, 1, 0, col1, alpha,
                        n2.x(), n2.y(), n2.z(), light, overlay);
                Mesh.addTintedVertex(c, pose, xC + c1 * r0, yC + s1 * r0, z0, 1, 1, col0, alpha,
                        n3.x(), n3.y(), n3.z(), light, overlay);
            }
        }
    }

    @Override
    public void renderStatic(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                             boolean showBumper, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        renderPaHornStatic(finish, sink, light, overlay);
    }

    @Override
    public boolean showsMovingParts() {
        return false;
    }

    @Override
    public CabinetRenderer.ClearShell clearShell(CabinetDesign design) {
        return CLEAR_SHELL;
    }

    @Override
    public boolean anchoredBase() {
        return true;
    }

    @Override
    public float mountOffsetY(SpeakerMount mount, CabinetRenderer.Layout layout) {
        return mount == SpeakerMount.WALL ? 0.0f : 1.5f;
    }

    @Override
    public float wallOffsetZ(CabinetRenderer.Layout layout) {
        return 0.0f;
    }

    @Override
    public void emitMountBase(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                              int light, int overlay) {
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float hornCy = 8.2f + dy;
        float trunnionZ = 9.8f + dz;
        if (mount == SpeakerMount.FLOOR) {
            Mesh.emitBoxUnits(pose, c, 5.15f, 0.0f, trunnionZ - 1.4f, 10.85f, 0.65f, trunnionZ + 1.4f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 5.15f, 0.65f, trunnionZ - 0.68f, 5.70f, hornCy + 0.68f,
                    trunnionZ + 0.68f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 10.30f, 0.65f, trunnionZ - 0.68f, 10.85f, hornCy + 0.68f,
                    trunnionZ + 0.68f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            emitPaHornWingBolts(pose, c, 5.15f, 10.85f, hornCy, trunnionZ, light, overlay);
        } else if (mount == SpeakerMount.WALL) {
            Mesh.emitBoxUnits(pose, c, 6.0f, hornCy - 1.6f, 15.40f, 10.0f, hornCy + 1.6f, 16.0f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 7.2f, hornCy - 0.8f, 14.95f, 8.8f, hornCy + 0.8f, 15.40f,
                    SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        } else {
            Mesh.emitBoxUnits(pose, c, 6.0f, 15.35f, trunnionZ - 1.6f, 10.0f, 16.0f, trunnionZ + 1.6f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 7.2f, 14.65f, trunnionZ - 0.8f, 8.8f, 15.35f, trunnionZ + 0.8f,
                    SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        }
    }

    private static void buildYoke(PoseStack scratch, GeometrySink sink, BracketKey key, int light) {
        SpeakerMount mount = key.mount();
        int overlay = key.overlay();
        float hornCy = 8.2f + key.design().mountOffsetY(mount);
        float trunnionZ = 9.8f + key.design().mountOffsetZ(mount);
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            if (mount == SpeakerMount.WALL) {
                Mesh.emitBoxUnits(pose, c, 5.15f, hornCy - 0.65f, 14.85f, 10.85f, hornCy + 0.65f, 15.35f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 5.15f, hornCy - 0.65f, trunnionZ - 0.65f, 5.70f, hornCy + 0.65f,
                        14.85f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 10.30f, hornCy - 0.65f, trunnionZ - 0.65f, 10.85f, hornCy + 0.65f,
                        14.85f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            } else {
                Mesh.emitBoxUnits(pose, c, 5.15f, 14.15f, trunnionZ - 0.65f, 10.85f, 14.70f,
                        trunnionZ + 0.65f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 5.15f, hornCy - 0.65f, trunnionZ - 0.65f, 5.70f, 14.15f,
                        trunnionZ + 0.65f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 10.30f, hornCy - 0.65f, trunnionZ - 0.65f, 10.85f, 14.15f,
                        trunnionZ + 0.65f, SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            }
            emitPaHornWingBolts(pose, c, 5.15f, 10.85f, hornCy, trunnionZ, light, overlay);
        }));
    }

    @Override
    public void applyPivot(CabinetDesign design, SpeakerMount mount, float totalPitch, float yawOffset,
                           PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float hornCy = 8.2f + dy;
        float trunnionZ = 9.8f + dz;
        if (mount == SpeakerMount.WALL) {
            if (yawOffset != 0f) {
                float studZ = CabinetRenderer.at(15.15f);
                poseStack.translate(0f, CabinetRenderer.at(hornCy), studZ);
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
                poseStack.translate(0f, -CabinetRenderer.at(hornCy), -studZ);
            }
            BracketKey key = new BracketKey(design, mount, true, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, PaHornTrim::buildYoke);
        } else if (mount == SpeakerMount.CEILING) {
            if (yawOffset != 0f) {
                float studY = CabinetRenderer.at(15.0f);
                poseStack.translate(0f, studY, CabinetRenderer.at(trunnionZ));
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
                poseStack.translate(0f, -studY, -CabinetRenderer.at(trunnionZ));
            }
            BracketKey key = new BracketKey(design, mount, true, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, PaHornTrim::buildYoke);
        }
        float pivotY = CabinetRenderer.at(hornCy);
        float pivotZ = CabinetRenderer.at(trunnionZ);
        poseStack.translate(0f, pivotY, pivotZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
        poseStack.translate(0f, -pivotY, -pivotZ);
        if (dy != 0f || dz != 0f) {
            poseStack.translate(0f, dy / 16f, dz / 16f);
        }
    }

    static void emitPaHornWingBolts(PoseStack.Pose pose, VertexConsumer c, float leftArmX, float rightArmX,
                                    float cy, float cz, int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, leftArmX - 0.25f, cy - 0.42f, cz - 0.42f,
                leftArmX + 0.65f, cy + 0.42f, cz + 0.42f, SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, leftArmX - 0.48f, cy - 0.85f, cz - 0.22f,
                leftArmX - 0.20f, cy + 0.85f, cz + 0.22f, 0x626A75, light, overlay);
        Mesh.emitBoxUnits(pose, c, rightArmX - 0.65f, cy - 0.42f, cz - 0.42f,
                rightArmX + 0.25f, cy + 0.42f, cz + 0.42f, SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, rightArmX + 0.20f, cy - 0.85f, cz - 0.22f,
                rightArmX + 0.48f, cy + 0.85f, cz + 0.22f, 0x626A75, light, overlay);
    }
}
