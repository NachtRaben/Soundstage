package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.client.render.SpeakerMounts.BracketKey;

// The stage monitor's U yoke, which it tilts in on every mount, and the handles recessed in its sides.
final class StageYokeTrim implements CabinetTrim {
    static final StageYokeTrim INSTANCE = new StageYokeTrim();
    static final CabinetRenderer.SideRectCutout HANDLES =
            new CabinetRenderer.SideRectCutout(7.0f, 10.65f, 1.15f, 1.05f);

    private StageYokeTrim() {}

    private static final CabinetRenderer.SideRectCutout[] SIDE_HANDLES = {HANDLES};

    @Override
    public CabinetRenderer.SideRectCutout[] sideHandles() {
        return SIDE_HANDLES;
    }

    @Override
    public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                          boolean showBumper, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.layout();
        boolean clear = finish.isTransparent();
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            CabinetRenderer.renderRecessedHandle(l.x0(), false, HANDLES.cy(),
                    HANDLES.cz(), HANDLES.halfH(), HANDLES.halfZ(),
                    clear, pose, c, light, overlay);
            CabinetRenderer.renderRecessedHandle(l.x1(), true, HANDLES.cy(),
                    HANDLES.cz(), HANDLES.halfH(), HANDLES.halfZ(),
                    clear, pose, c, light, overlay);
        }));
    }

    @Override
    public boolean anchoredBase() {
        return true;
    }

    @Override
    public float mountOffsetY(SpeakerMount mount, CabinetRenderer.Layout layout) {
        return mount == SpeakerMount.WALL ? 1.0f : 2.5f;
    }

    @Override
    public float wallOffsetZ(CabinetRenderer.Layout layout) {
        return 0.5f;
    }

    @Override
    public void emitMountBase(CabinetDesign design, SpeakerMount mount, PoseStack.Pose pose, VertexConsumer c,
                              int light, int overlay) {
        CabinetRenderer.Layout l = design.mountLayout();
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float cy = (l.y0() + l.y1()) * 0.5f + dy;
        float cz = (l.z0() + l.z1()) * 0.5f + dz;
        if (mount == SpeakerMount.FLOOR) {
            Mesh.emitBoxUnits(pose, c, 0.4f, 0.0f, 4.2f, 15.6f, 0.7f, 12.2f, SpeakerMounts.BRACKET_BASE_RGB,
                    light, overlay);
            Mesh.emitBoxUnits(pose, c, 0.1f, 0.7f, 7.35f, 0.92f, 7.9f, 9.05f, SpeakerMounts.BRACKET_ARM_RGB,
                    light, overlay);
            Mesh.emitBoxUnits(pose, c, 15.08f, 0.7f, 7.35f, 15.9f, 7.9f, 9.05f, SpeakerMounts.BRACKET_ARM_RGB,
                    light, overlay);
            SpeakerMounts.emitTrunnionBolts(pose, c, 7.0f, 8.2f, light, overlay);
        } else if (mount == SpeakerMount.WALL) {
            Mesh.emitBoxUnits(pose, c, 3.0f, cy - 2.2f, 15.25f, 13.0f, cy + 2.2f, 16.0f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 6.8f, cy - 1.0f, 14.35f, 9.2f, cy + 1.0f, 15.25f,
                    SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        } else {
            Mesh.emitBoxUnits(pose, c, 3.0f, 15.25f, cz - 2.2f, 13.0f, 16.0f, cz + 2.2f,
                    SpeakerMounts.BRACKET_BASE_RGB, light, overlay);
            Mesh.emitBoxUnits(pose, c, 6.8f, 14.35f, cz - 1.0f, 9.2f, 15.25f, cz + 1.0f,
                    SpeakerMounts.BRACKET_BOLT_RGB, light, overlay);
        }
    }

    private static void buildYoke(PoseStack scratch, GeometrySink sink, BracketKey key, int light) {
        CabinetDesign design = key.design();
        SpeakerMount mount = key.mount();
        int overlay = key.overlay();
        CabinetRenderer.Layout l = design.mountLayout();
        float cy = (l.y0() + l.y1()) * 0.5f + design.mountOffsetY(mount);
        float cz = (l.z0() + l.z1()) * 0.5f + design.mountOffsetZ(mount);
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) -> {
            if (mount == SpeakerMount.WALL) {
                Mesh.emitBoxUnits(pose, c, 0.1f, cy - 0.8f, 14.0f, 15.9f, cy + 0.8f, 14.85f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 0.1f, cy - 0.8f, cz - 0.85f, 0.92f, cy + 0.8f, 14.0f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 15.08f, cy - 0.8f, cz - 0.85f, 15.9f, cy + 0.8f, 14.0f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            } else {
                Mesh.emitBoxUnits(pose, c, 0.1f, 14.0f, cz - 0.8f, 15.9f, 14.85f, cz + 0.8f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 0.1f, cy - 0.85f, cz - 0.8f, 0.92f, 14.0f, cz + 0.8f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
                Mesh.emitBoxUnits(pose, c, 15.08f, cy - 0.85f, cz - 0.8f, 15.9f, 14.0f, cz + 0.8f,
                        SpeakerMounts.BRACKET_ARM_RGB, light, overlay);
            }
            SpeakerMounts.emitTrunnionBolts(pose, c, cy, cz, light, overlay);
        }));
    }

    @Override
    public void applyPivot(CabinetDesign design, SpeakerMount mount, float totalPitch, float yawOffset,
                           PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        CabinetRenderer.Layout l = design.mountLayout();
        float dy = design.mountOffsetY(mount);
        float dz = design.mountOffsetZ(mount);
        float cy = (l.y0() + l.y1()) * 0.5f + dy;
        float cz = (l.z0() + l.z1()) * 0.5f + dz;
        if (mount == SpeakerMount.WALL) {
            if (yawOffset != 0f) {
                float studZ = CabinetRenderer.at(14.8f);
                poseStack.translate(0f, CabinetRenderer.at(cy), studZ);
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
                poseStack.translate(0f, -CabinetRenderer.at(cy), -studZ);
            }
            BracketKey key = new BracketKey(design, mount, true, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, StageYokeTrim::buildYoke);
        } else if (mount == SpeakerMount.CEILING) {
            if (yawOffset != 0f) {
                float studY = CabinetRenderer.at(14.8f);
                poseStack.translate(0f, studY, CabinetRenderer.at(cz));
                poseStack.mulPose(Axis.YP.rotationDegrees(-yawOffset));
                poseStack.translate(0f, -studY, -CabinetRenderer.at(cz));
            }
            BracketKey key = new BracketKey(design, mount, true, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, StageYokeTrim::buildYoke);
        }
        float pivotY = CabinetRenderer.at(cy);
        float pivotZ = CabinetRenderer.at(cz);
        poseStack.translate(0f, pivotY, pivotZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(totalPitch));
        poseStack.translate(0f, -pivotY, -pivotZ);
        if (dy != 0f || dz != 0f) {
            poseStack.translate(0f, dy / 16f, dz / 16f);
        }
    }
}
