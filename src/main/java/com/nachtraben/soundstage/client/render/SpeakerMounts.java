package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;

final class SpeakerMounts {
    private SpeakerMounts() {}

    static final int BRACKET_BASE_RGB = 0x181A1E;
    static final int BRACKET_ARM_RGB = 0x22252B;
    static final int BRACKET_BOLT_RGB = 0x454B54;
    record BracketKey(CabinetDesign design, SpeakerMount mount, boolean yokePart, int overlay) {}

    static void renderMountBase(CabinetDesign design, SpeakerMount mount, PoseStack poseStack,
                                GeometrySink sink, int light, int overlay) {
        // This trim has no base, so there is nothing to bake or look up.
        if (!design.trim().hasMountBase()) return;
        BracketKey key = new BracketKey(design, mount, false, overlay);
        StaticMesh.shared().render(key, light, poseStack, sink, key, SpeakerMounts::buildMountBase);
    }

    private static void buildMountBase(PoseStack scratch, GeometrySink sink, BracketKey key, int light) {
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                key.design().trim().emitMountBase(key.design(), key.mount(), pose, c, light, key.overlay())));
    }

    // The plain cabinet's wall plate or ceiling hanger; on the floor it stands on its own.
    static void emitBracket(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                            int light, int overlay) {
        CabinetRenderer.Layout l = design.mountLayout();
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float cy = (l.y0() + l.y1()) * 0.5f + dy;
        float cz = (l.z0() + l.z1()) * 0.5f + dz;
        float spanW = l.x1() - l.x0();

        if (mount == SpeakerMount.WALL) {
            float backZ = l.z1() + dz;
            if (design.wideBracket()) {
                float plateH = Math.min(3.4f, (l.y1() - l.y0()) * 0.75f);
                float leftBx = l.x0() + Math.min(4.0f, spanW * 0.25f);
                float rightBx = l.x1() - Math.min(4.0f, spanW * 0.25f);
                for (float bx : new float[]{leftBx, rightBx}) {
                    Mesh.emitBoxUnits(pose, c, bx - 1.5f, cy - plateH * 0.5f, 15.35f,
                            bx + 1.5f, cy + plateH * 0.5f, 16.0f, BRACKET_BASE_RGB, light, overlay);
                    if (backZ < 15.2f) {
                        Mesh.emitBoxUnits(pose, c, bx - 0.65f, cy - 0.65f, backZ - 0.1f,
                                bx + 0.65f, cy + 0.65f, 15.35f, BRACKET_ARM_RGB, light, overlay);
                        Mesh.emitBoxUnits(pose, c, bx - 0.95f, cy - 0.95f, backZ - 0.25f,
                                bx + 0.95f, cy + 0.95f, backZ + 0.55f, BRACKET_BOLT_RGB, light, overlay);
                    }
                }
            } else {
                Mesh.emitBoxUnits(pose, c, 5.8f, cy - 2.2f, 15.3f, 10.2f, cy + 2.2f, 16.0f,
                        BRACKET_BASE_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 7.2f, cy - 0.8f, backZ - 0.1f, 8.8f, cy + 0.8f, 15.3f,
                        BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 6.85f, cy - 1.1f, backZ - 0.25f, 9.15f, cy + 1.1f, backZ + 0.75f,
                        BRACKET_BOLT_RGB, light, overlay);
            }
        } else if (mount == SpeakerMount.CEILING) {
            float topY = l.y1() + dy;
            if (design.wideBracket()) {
                float leftBx = l.x0() + Math.min(4.0f, spanW * 0.25f);
                float rightBx = l.x1() - Math.min(4.0f, spanW * 0.25f);
                for (float bx : new float[]{leftBx, rightBx}) {
                    Mesh.emitBoxUnits(pose, c, bx - 1.5f, 15.35f, cz - 1.5f,
                            bx + 1.5f, 16.0f, cz + 1.5f, BRACKET_BASE_RGB, light, overlay);
                    if (topY < 15.35f) {
                        Mesh.emitBoxUnits(pose, c, bx - 0.58f, topY - 0.15f, cz - 0.58f,
                                bx + 0.58f, 15.35f, cz + 0.58f, BRACKET_ARM_RGB, light, overlay);
                        Mesh.emitBoxUnits(pose, c, bx - 0.9f, topY - 0.2f, cz - 0.9f,
                                bx + 0.9f, topY + 0.6f, cz + 0.9f, BRACKET_BOLT_RGB, light, overlay);
                    }
                }
            } else {
                Mesh.emitBoxUnits(pose, c, 5.8f, 15.35f, cz - 2.1f, 10.2f, 16.0f, cz + 2.1f,
                        BRACKET_BASE_RGB, light, overlay);
                if (topY < 15.35f) {
                    Mesh.emitBoxUnits(pose, c, 7.2f, topY - 0.15f, cz - 0.8f,
                            8.8f, 15.35f, cz + 0.8f, BRACKET_ARM_RGB, light, overlay);
                    Mesh.emitBoxUnits(pose, c, 6.85f, topY - 0.2f, cz - 1.1f,
                            9.15f, topY + 0.65f, cz + 1.1f, BRACKET_BOLT_RGB, light, overlay);
                }
            }
        }
    }

    static void emitTrunnionBolts(PoseStack.Pose pose, VertexConsumer c,
                                          float cy, float cz, int light, int overlay) {
        emitSideBolts(pose, c, 0.0f, 16.0f, cy, cz, light, overlay);
    }

    static void emitSideBolts(PoseStack.Pose pose, VertexConsumer c, float leftX, float rightX,
                                      float cy, float cz, int light, int overlay) {
        Mesh.emitBoxUnits(pose, c, leftX, cy - 0.75f, cz - 0.75f, leftX + 1.05f, cy + 0.75f, cz + 0.75f,
                BRACKET_BOLT_RGB, light, overlay);
        Mesh.emitBoxUnits(pose, c, rightX - 1.05f, cy - 0.75f, cz - 0.75f, rightX, cy + 0.75f, cz + 0.75f,
                BRACKET_BOLT_RGB, light, overlay);
    }

    static void applyMountedPivot(CabinetDesign design, SpeakerMount mount, float totalPitch,
                                 float yawOffset, PoseStack poseStack, GeometrySink sink,
                                 int light, int overlay) {
        design.trim().applyPivot(design, mount, totalPitch, yawOffset, poseStack, sink, light, overlay);
    }

    // The plain bracket's pivot: at the plate on a wall, under the hanger on a ceiling, mid-cabinet on the floor.
    static void applyBracketPivot(CabinetDesign design, SpeakerMount mount, float totalPitch, float yawOffset,
                                  PoseStack poseStack) {
        CabinetRenderer.Layout l = design.mountLayout();
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float cy = (l.y0() + l.y1()) * 0.5f + dy;
        float cz = (l.z0() + l.z1()) * 0.5f + dz;

        float pivotY = mount == SpeakerMount.CEILING
                ? CabinetRenderer.at(Math.min(15.0f, l.y1() + dy)) : CabinetRenderer.at(cy);
        float pivotZ = mount == SpeakerMount.WALL
                ? CabinetRenderer.at(l.z1() + dz) : CabinetRenderer.at(cz);
        poseStack.translate(0f, pivotY, pivotZ);
        if (yawOffset != 0f && l.x1() - l.x0() <= 16.5f) {
            poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
        }
        if (totalPitch != 0f) {
            poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
        }
        poseStack.translate(0f, -pivotY, -pivotZ);
        if (dy != 0f || dz != 0f) {
            poseStack.translate(0f, dy / 16f, dz / 16f);
        }
    }
}
