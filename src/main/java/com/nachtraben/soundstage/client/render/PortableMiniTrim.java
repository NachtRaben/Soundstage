package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.WooferKinematics;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;

final class PortableMiniTrim implements CabinetTrim {
    static final PortableMiniTrim INSTANCE = new PortableMiniTrim();

    private PortableMiniTrim() {}

    static void renderPortableMiniTrim(PoseStack.Pose pose, VertexConsumer c, int light, int overlay) {
        for (float fx : new float[]{4.35f, 10.85f}) {
            for (float fz : new float[]{6.35f, 8.85f}) {
                Mesh.emitBoxUnits(pose, c, fx, 0.0f, fz, fx + 0.80f, 0.12f, fz + 0.80f,
                        0x141619, light, overlay);
            }
        }

        for (int side = 0; side < 2; side++) {
            boolean right = side == 1;
            float wx = right ? 12.0f : 4.0f;
            float ox = right ? 12.16f : 3.84f;
            float xLo = Math.min(wx, ox), xHi = Math.max(wx, ox);
            Mesh.emitBoxUnits(pose, c, xLo, 0.65f, 6.65f, xHi, 3.35f, 9.35f, 0x25282E, light, overlay);
            Mesh.emitBoxUnits(pose, c, right ? 12.10f : 3.82f, 0.90f, 6.90f, right ? 12.18f : 3.90f, 3.10f, 9.10f,
                    0x14161A, light, overlay);
        }

        Mesh.emitBoxUnits(pose, c, 6.00f, 3.98f, 7.45f, 10.00f, 4.10f, 8.55f, 0x181A1E, light, overlay);
        Mesh.emitBoxUnits(pose, c, 6.45f, 4.10f, 7.88f, 7.15f, 4.20f, 8.12f, 0x626973, light, overlay);
        Mesh.emitBoxUnits(pose, c, 7.72f, 4.10f, 7.78f, 8.28f, 4.22f, 8.22f, 0x8A929E, light, overlay);
        Mesh.emitBoxUnits(pose, c, 8.85f, 4.10f, 7.88f, 9.55f, 4.20f, 8.12f, 0x626973, light, overlay);
        Mesh.emitBoxUnits(pose, c, 9.08f, 4.10f, 7.65f, 9.32f, 4.20f, 8.35f, 0x626973, light, overlay);
        Mesh.emitBoxUnits(pose, c, 10.42f, 3.98f, 7.82f, 10.78f, 4.12f, 8.18f, 0x162228, light, overlay);

        Mesh.emitBoxUnits(pose, c, 3.78f, 3.15f, 9.35f, 4.10f, 3.65f, 9.85f, 0x6E7680, light, overlay);
        Mesh.emitBoxUnits(pose, c, 2.85f, 3.35f, 9.50f, 3.82f, 3.62f, 9.78f, 0x2D3540, light, overlay);
        Mesh.emitBoxUnits(pose, c, 2.65f, 2.95f, 9.50f, 2.95f, 3.55f, 10.55f, 0x3D4754, light, overlay);
        Mesh.emitBoxUnits(pose, c, 2.85f, 2.90f, 10.35f, 3.85f, 3.18f, 10.65f, 0x2D3540, light, overlay);
        Mesh.emitBoxUnits(pose, c, 3.65f, 2.92f, 9.58f, 4.02f, 3.25f, 10.50f, 0x3D4754, light, overlay);
    }

    private static final float RADIATOR_UNIT_PX = 0.16f / WooferKinematics.MAX_TRAVEL;
    private static final float RADIATOR_HALF_PX = 0.98f;

    static void renderPortableMiniRadiatorsDynamic(float excursion, PoseStack poseStack,
                                                   GeometrySink sink,
                                                   int light, int overlay) {
        float scale = RADIATOR_UNIT_PX / 16f;
        for (int side = 0; side < 2; side++) {
            poseStack.pushPose();
            poseStack.translate(CabinetRenderer.at(side == 0 ? 3.84f : 12.16f), CabinetRenderer.at(2.0f),
                    CabinetRenderer.at(8.0f));
            poseStack.mulPose(Axis.YP.rotationDegrees(side == 0 ? 90f : -90f));
            poseStack.scale(scale, scale, scale);
            WooferRenderer.renderMovingPart(WooferRenderer.Part.MINI_RADIATOR, false, excursion, poseStack, sink,
                    light, overlay);
            poseStack.popPose();
        }
    }

    static void emitRadiator(PoseStack.Pose pose, VertexConsumer c, WooferKinematics.Pose woofer,
                             boolean weighted, boolean interior, int light, int overlay) {
        float k = 1f / RADIATOR_UNIT_PX;
        float z = weighted ? 0f : woofer.displacement();
        int rigid = weighted ? Mesh.weightOverlay(1f) : overlay;
        float h = RADIATOR_HALF_PX * k;
        Mesh.emitBox(pose, c, -h, -h, -0.10f * k + z, h, h, 0.04f * k + z, 0x2A2E35, light, rigid);
        Mesh.emitBox(pose, c, -0.68f * k, -0.68f * k, -0.14f * k + z, 0.68f * k, 0.68f * k, -0.08f * k + z,
                0x404650, light, rigid);
    }

    @Override
    public void emitParts(CabinetDesign design, SpeakerFinish finish, boolean grille, boolean hasAbove,
                          boolean showBumper, GeometrySink sink, int light, int overlay) {
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, c) ->
                renderPortableMiniTrim(pose, c, light, overlay)));
    }

    @Override
    public boolean movesOwnParts() {
        return true;
    }

    @Override
    public void renderMovingParts(float excursion, PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        renderPortableMiniRadiatorsDynamic(excursion, poseStack, sink, light, overlay);
    }

    // Both end plates, each RADIATOR_HALF_PX either side of its centre.
    @Override
    public float ownRadiatorAreaPx() {
        float side = 2f * RADIATOR_HALF_PX;
        return 2f * side * side;
    }

    @Override
    public float ownUnitPx() {
        return RADIATOR_UNIT_PX;
    }

    @Override
    public void renderLive(boolean playing, GeometrySink sink, int overlay) {
        if (playing) sink.emit(AtlasSprites.CUTOUT, miniLed(overlay));
    }

    private static int miniLedOverlay;
    private static GeometrySink.Emitter miniLed;

    // The overlay is the same every frame, so the emitter is built once; render thread only.
    private static GeometrySink.Emitter miniLed(int overlay) {
        GeometrySink.Emitter led = miniLed;
        if (led == null || miniLedOverlay != overlay) {
            led = AtlasSprites.white((pose, c) -> Mesh.emitBoxUnits(pose, c, 10.45f, 4.02f, 7.85f, 10.75f, 4.16f,
                    8.15f, 0x44EEFF, RenderLight.FULL_BRIGHT, overlay));
            miniLed = led;
            miniLedOverlay = overlay;
        }
        return led;
    }
}
