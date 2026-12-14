package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import net.minecraft.util.Mth;

final class InCeilingTrim implements CabinetTrim {
    static final InCeilingTrim INSTANCE = new InCeilingTrim();

    private InCeilingTrim() {}

    static int scaleRgb(int rgb, float factor) {
        int r = Mth.clamp(Math.round(((rgb >> 16) & 0xFF) * factor), 0, 255);
        int g = Mth.clamp(Math.round(((rgb >> 8) & 0xFF) * factor), 0, 255);
        int b = Mth.clamp(Math.round((rgb & 0xFF) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    static void renderInCeilingTrim(CabinetRenderer.Layout l, SpeakerFinish finish, boolean showInnerFace,
                                            PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        float rim = 0.20f;
        int bezelRgb;
        int innerBezelRgb;
        if (finish.isTransparent()) {
            bezelRgb = 0x2A2D32;
            innerBezelRgb = 0x202328;
        } else {
            int col = finish.casingBlock().defaultMapColor().col;
            bezelRgb = col == 0 ? 0xD4D8DF : col;
            innerBezelRgb = scaleRgb(bezelRgb, 0.90f);
        }
        Mesh.emitBoxUnits(pose, c, l.x0() - rim, l.y1() - 0.10f, l.z0() - 0.06f,
                l.x1() + rim, l.y1() + rim, l.z0() + 0.36f, bezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x0() - rim, l.y0() - rim, l.z0() - 0.06f,
                l.x1() + rim, l.y0() + 0.10f, l.z0() + 0.36f, bezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x0() - rim, l.y0() + 0.10f, l.z0() - 0.06f,
                l.x0() + 0.10f, l.y1() - 0.10f, l.z0() + 0.36f, bezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x1() - 0.10f, l.y0() + 0.10f, l.z0() - 0.06f,
                l.x1() + rim, l.y1() - 0.10f, l.z0() + 0.36f, bezelRgb, light, overlay);

        Mesh.emitBoxUnits(pose, c, l.x0() + 0.05f, l.y1() - 0.50f, l.z0() - 0.12f,
                l.x1() - 0.05f, l.y1() - 0.05f, l.z0() + 0.06f, innerBezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x0() + 0.05f, l.y0() + 0.05f, l.z0() - 0.12f,
                l.x1() - 0.05f, l.y0() + 0.50f, l.z0() + 0.06f, innerBezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x0() + 0.05f, l.y0() + 0.50f, l.z0() - 0.12f,
                l.x0() + 0.50f, l.y1() - 0.50f, l.z0() + 0.06f, innerBezelRgb, light, overlay);
        Mesh.emitBoxUnits(pose, c, l.x1() - 0.50f, l.y0() + 0.50f, l.z0() - 0.12f,
                l.x1() - 0.05f, l.y1() - 0.50f, l.z0() + 0.06f, innerBezelRgb, light, overlay);

        float cx = CabinetRenderer.at(8.0f), cy = CabinetRenderer.at(8.0f);
        float canR = 5.15f / 16f;
        Mesh.emitOffsetCylinderShell(pose, c, cx, cy, canR,
                CabinetRenderer.at(1.72f), CabinetRenderer.at(l.z1() + 0.02f), 0x2F343B, light, overlay);
        Mesh.emitOffsetDisc(pose, c, cx, cy, canR, CabinetRenderer.at(l.z1() + 0.02f),
                0x25292F, 1f, light, overlay);

        if (!showInnerFace) return;

        float bz = l.baffleZ();
        for (float sx : new float[]{1.75f, 14.25f}) {
            for (float sy : new float[]{1.75f, 14.25f}) {
                float bx = CabinetRenderer.at(sx), by = CabinetRenderer.at(sy);
                Mesh.emitOffsetCylinderShell(pose, c, bx, by, 0.40f / 16f,
                        CabinetRenderer.at(bz - 0.06f), CabinetRenderer.at(bz + 0.02f), 0x262A30, light, overlay);
                Mesh.emitOffsetDisc(pose, c, bx, by, 0.40f / 16f, CabinetRenderer.at(bz - 0.06f),
                        0x2D3239, -1f, light, overlay);
                Mesh.emitOffsetDisc(pose, c, bx, by, 0.25f / 16f, CabinetRenderer.at(bz - 0.07f),
                        0x101215, -1f, light, overlay);
                Mesh.emitOffsetDisc(pose, c, bx, by, 0.15f / 16f, CabinetRenderer.at(bz - 0.08f),
                        0x9CA4AE, -1f, light, overlay);
            }
        }

        PaHornTrim.emitRevolvedProfileZ(pose, c, 8.0f, 8.0f,
                new float[]{bz + 0.02f, bz - 0.02f, bz - 0.06f, bz - 0.18f},
                new float[]{5.68f, 5.65f, 5.25f, 4.82f},
                new int[]{0x22262C, 0x2E333B, 0x3C424B, 0x49505A}, 255, false, light, overlay);
    }

    @Override
    public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                          boolean showBumper, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.layout();
        boolean clear = finish.isTransparent();
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                renderInCeilingTrim(l, finish, clear || !grille, pose, c, light, overlay)));
    }

    // The back-can is sealed flush at 2 px, so no deep open-back motor sits behind it.
    @Override
    public boolean showsDriverInterior() {
        return false;
    }

    @Override
    public float mountOffsetY(SpeakerMount mount, CabinetRenderer.Layout layout) {
        return 0.0f;
    }

    @Override
    public boolean hasMountBase() {
        return false;
    }

    @Override
    public void applyPivot(CabinetDesign design, SpeakerMount mount, float totalPitch, float yawOffset,
                           PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        if (mount == SpeakerMount.WALL) {
            poseStack.translate(0f, 0f, CabinetRenderer.at(16.0f));
            if (yawOffset != 0f) {
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
            }
            if (totalPitch != 0f) {
                poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
            }
            poseStack.translate(0f, 0f, -CabinetRenderer.at(2.0f));
        } else {
            poseStack.translate(0f, CabinetRenderer.at(16.0f), CabinetRenderer.at(8.0f));
            if (yawOffset != 0f) {
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
            }
            poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
            poseStack.translate(0f, -CabinetRenderer.at(8.0f), -CabinetRenderer.at(2.0f));
        }
    }
}
