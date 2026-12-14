package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import net.minecraft.util.Mth;

final class HeritageTrim implements CabinetTrim {
    static final HeritageTrim INSTANCE = new HeritageTrim(false);
    private static final HeritageTrim MIRRORED = new HeritageTrim(true);

    private final boolean mirrored;

    private HeritageTrim(boolean mirrored) {
        this.mirrored = mirrored;
    }

    static void emitHeritageRiser(PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        int woodDark = 0x281C14;
        int woodTrim = 0x1D130D;
        int padRgb = 0x131518;
        float zFront = 3.4f, zRear = 12.3f;
        float yBase = 0.22f, yTopFront = 2.04f, yTopRear = 0.95f;
        float dz = zRear - zFront, dy = yTopRear - yTopFront;
        float len = Mth.sqrt(dz * dz + dy * dy);
        float nySlope = dz / len, nzSlope = -dy / len;
        for (float rx : new float[]{1.25f, 13.75f}) {
            Mesh.emitBoxUnits(pose, c, rx, 0.0f, 3.4f, rx + 1.0f, 0.22f, 4.6f, padRgb, light, overlay);
            Mesh.emitBoxUnits(pose, c, rx, 0.0f, 11.1f, rx + 1.0f, 0.22f, 12.3f, padRgb, light, overlay);
            float x0 = CabinetRenderer.at(rx), x1 = CabinetRenderer.at(rx + 1.0f);
            float yb = CabinetRenderer.at(yBase);
            float yf = CabinetRenderer.at(yTopFront), yr = CabinetRenderer.at(yTopRear);
            float zf = CabinetRenderer.at(zFront), zr = CabinetRenderer.at(zRear);
            Mesh.emitQuad(pose, c, x0, yf, zf, x0, yr, zr, x1, yr, zr, x1, yf, zf,
                    woodDark, 255, 0f, nySlope, nzSlope, light, overlay);
            Mesh.emitQuad(pose, c, x0, yb, zf, x1, yb, zf, x1, yb, zr, x0, yb, zr,
                    woodDark, 255, 0f, -1f, 0f, light, overlay);
            Mesh.emitQuad(pose, c, x0, yb, zf, x0, yf, zf, x1, yf, zf, x1, yb, zf,
                    woodDark, 255, 0f, 0f, -1f, light, overlay);
            Mesh.emitQuad(pose, c, x1, yb, zr, x1, yr, zr, x0, yr, zr, x0, yb, zr,
                    woodDark, 255, 0f, 0f, 1f, light, overlay);
            Mesh.emitQuad(pose, c, x0, yb, zr, x0, yr, zr, x0, yf, zf, x0, yb, zf,
                    woodDark, 255, -1f, 0f, 0f, light, overlay);
            Mesh.emitQuad(pose, c, x1, yb, zf, x1, yf, zf, x1, yr, zr, x1, yb, zr,
                    woodDark, 255, 1f, 0f, 0f, light, overlay);
        }
        Mesh.emitBoxUnits(pose, c, 2.25f, 0.22f, 3.4f, 13.75f, 1.90f, 4.3f, woodTrim, light, overlay);
        Mesh.emitBoxUnits(pose, c, 2.25f, 0.22f, 11.4f, 13.75f, 0.95f, 12.3f, woodTrim, light, overlay);
    }

    static void renderHeritageLPads(float baffleZ, boolean mirrored, PoseStack.Pose pose, VertexConsumer c,
                                            int light, int overlay) {
        float[] xs = mirrored ? new float[]{4.6f, 2.8f} : new float[]{11.4f, 13.2f};
        float[] angles = {-35f, 28f};
        for (int i = 0; i < 2; i++) {
            float kx = CabinetRenderer.at(xs[i]), ky = CabinetRenderer.at(4.4f);
            float rOuter = 0.50f / 16f;
            float rCap = 0.42f / 16f;
            float z0 = CabinetRenderer.at(baffleZ);
            float zMid = CabinetRenderer.at(baffleZ - 0.16f);
            float zFront = CabinetRenderer.at(baffleZ - 0.25f);
            Mesh.emitOffsetCylinderShell(pose, c, kx, ky, rOuter, zMid, z0, 0x9AA2AC, light, overlay);
            Mesh.emitOffsetCylinderShell(pose, c, kx, ky, rCap, zFront, zMid, 0xCBD2DA, light, overlay);
            Mesh.emitOffsetDisc(pose, c, kx, ky, rCap, zFront, 0xD8DFE6, -1f, light, overlay);

            float rad = (float) Math.toRadians(angles[i]);
            float dx = Mth.sin(rad), dy = Mth.cos(rad);
            float px = -dy, py = dx;
            float halfW = 0.07f / 16f;
            float l0 = 0.04f / 16f, l1 = rCap * 0.86f;
            float pz = CabinetRenderer.at(baffleZ - 0.265f);
            Mesh.emitQuad(pose, c,
                    kx + dx * l0 + px * halfW, ky + dy * l0 + py * halfW, pz,
                    kx + dx * l1 + px * halfW, ky + dy * l1 + py * halfW, pz,
                    kx + dx * l1 - px * halfW, ky + dy * l1 - py * halfW, pz,
                    kx + dx * l0 - px * halfW, ky + dy * l0 - py * halfW, pz,
                    0x1A1C20, 255, 0, 0, -1f, light, overlay);
        }
    }

    @Override
    public CabinetTrim mirrored() {
        return mirrored ? INSTANCE : MIRRORED;
    }

    @Override
    public void emitBaffleParts(CabinetDesign design, GeometrySink sink, int light, int overlay) {
        float baffleZ = design.layout().baffleZ();
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                renderHeritageLPads(baffleZ, mirrored, pose, c, light, overlay)));
    }

    @Override
    public boolean anchoredBase() {
        return true;
    }

    @Override
    public void emitMountBase(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                              int light, int overlay) {
        emitHeritageRiser(pose, c, light, overlay);
    }

    @Override
    public void applyPivot(CabinetDesign design, SpeakerMount mount, float totalPitch, float yawOffset,
                           PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.mountLayout();
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float cy = (l.y0() + l.y1()) * 0.5f + dy;
        float cz = (l.z0() + l.z1()) * 0.5f + dz;
        float pivotY = CabinetRenderer.at(cy);
        float pivotZ = CabinetRenderer.at(cz);
        poseStack.translate(0f, pivotY, pivotZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
        poseStack.translate(0f, -pivotY, -pivotZ);
    }
}
