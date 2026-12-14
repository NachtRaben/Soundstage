package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.ReceiverBlock;
import com.nachtraben.soundstage.block.ReceiverBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.core.BlendLayer;
import com.nachtraben.soundstage.core.KnobSweep;
import com.nachtraben.soundstage.core.PackedLight;
import dev.armadeus.armalib.render.ArmaBlockEntityRenderer;
import dev.armadeus.armalib.render.Cameras;
import dev.armadeus.armalib.render.DrawTarget;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.function.IntFunction;

import static com.nachtraben.soundstage.client.render.CabinetRenderer.at;

public class ReceiverBlockEntityRenderer extends ArmaBlockEntityRenderer<ReceiverBlockEntity> {

    private static final ResourceLocation LED_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/led.png");

    private static final float PX_PER_UNIT = 16f;
    private static final float FACE_HEIGHT_UNITS = 6f;
    private static final float FACE_ORIGIN_UNITS = 15f;

    private static final float METER_W = 72f;
    private static final float METER_H = 56f;
    private static final float METER_Y = 14f;
    private static final float LEFT_METER_X = 16f;
    private static final float RIGHT_METER_X = LEFT_METER_X + METER_W + 8f;
    private static final float DIAL_INSET = 3f;
    private static final float NEEDLE_RADIUS_PX = 34f;
    private static final float NEEDLE_PIVOT_Y_PX = METER_Y + METER_H - DIAL_INSET - 2f;

    private static final float SWEEP_REST_DEG = -140f;
    private static final float SWEEP_FULL_DEG = -40f;

    private static final float NEEDLE_Z = at(0.9f);

    private static final float NEEDLE_WIDTH_PIVOT_PX = 2.4f;
    private static final float NEEDLE_WIDTH_TIP_PX = 1.0f;

    private static final int NEEDLE_R = 44, NEEDLE_G = 41, NEEDLE_B = 36;

    private static final float BUTTON_FIRST_X_PX = 30f;
    private static final float BUTTON_PITCH_PX = 16f;
    private static final float BUTTON_W_PX = 10f;
    private static final float BUTTON_TOP_PX = 74f;
    private static final float BUTTON_H_PX = 8f;

    private static final float KNOB_X_PX = 190f;
    private static final float KNOB_Y_PX = 44f;
    private static final float KNOB_RADIUS_PX = 17f;
    private static final float KNOB_FRONT_Z = at(0.2f);
    private static final float KNOB_BACK_Z = at(1.0f);

    private static final ResourceLocation TUBE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/receiver_tube.png");

    private static final ResourceLocation HALO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/block/tube_halo.png");

    private static final float FILAMENT_RADIUS = 0.98f;
    private static final float FILAMENT_BOTTOM = 7.1f;
    private static final float FILAMENT_TOP = 11.1f;

    private static final float POOL_HALF = 4.6f;
    private static final float POOL_HEIGHT = 6.74f;

    private static final float BACKLIGHT_GAIN = 1.6f;
    private static final float HALO_GAIN = 0.75f;
    private static final float POOL_GAIN = 1.4f;

    private static final float HALO_HALF_WIDTH = 3.0f;
    private static final float HALO_HALF_HEIGHT = 4.2f;
    private static final float HALO_CENTER_Y = 9.4f;

    private static final int GLOW_R = 255, GLOW_G = 148, GLOW_B = 58;

    private static final float FACE_Z = at(1.0f);
    private static final float KEY_OUT_UNITS = 0.45f;
    private static final float KEY_IN_UNITS = 0.12f;

    private static float units(float blockUnits) {
        return blockUnits / 16f;
    }

    private static float faceX(float artPx) {
        return at(FACE_ORIGIN_UNITS - artPx / PX_PER_UNIT);
    }

    private static float faceY(float artPx) {
        return at(FACE_HEIGHT_UNITS - artPx / PX_PER_UNIT);
    }

    private static float pxLength(float artPx) {
        return artPx / PX_PER_UNIT / 16f;
    }

    public ReceiverBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(ReceiverBlockEntity blockEntity, float partialTick, PoseStack poseStack, DrawTarget target,
                       int light, int overlay) {
        // The game draws a removed block entity until its section rebuilds; the block is gone, so draw nothing.
        if (blockEntity.isRemoved()) return;
        draw(blockEntity, partialTick, poseStack, GeometrySinks.of(poseStack, target), light, overlay, target);
    }

    private record ReceiverStaticKey(SpeakerFinish finish, int overlay) {}

    private static final StaticMesh BACKLIGHT_MESH = new StaticMesh();

    private record GlassKey(int overlay) {}

    private record BacklightKey(int overlay) {}

    private static final StaticMesh POOL_MESH = new StaticMesh();
    private static final StaticMesh HALO_MESH = new StaticMesh();
    private static final StaticMesh METER_BACKLIGHT_MESH = new StaticMesh();

    private record IndicatorGlowKey(boolean playing, boolean loop, boolean shuffle, boolean locked,
                                    boolean signal, int volume, int overlay) {}

    private record GlowKey(int overlay) {}

    // A bake key kept until the overlay it depends on changes, so a steady frame makes no new key.
    private static final class OverlayKeys<K> {
        private final IntFunction<K> make;
        private K last;
        private int overlay;

        OverlayKeys(IntFunction<K> make) {
            this.make = make;
        }

        K of(int overlay) {
            if (last == null || this.overlay != overlay) {
                last = make.apply(overlay);
                this.overlay = overlay;
            }
            return last;
        }
    }

    private static final OverlayKeys<GlowKey> GLOW_KEYS = new OverlayKeys<>(GlowKey::new);
    private static final OverlayKeys<GlassKey> GLASS_KEYS = new OverlayKeys<>(GlassKey::new);
    private static final OverlayKeys<BacklightKey> BACKLIGHT_KEYS = new OverlayKeys<>(BacklightKey::new);

    // The last receiver's keys; a room of receivers in one state draws every frame without a new one.
    private static ReceiverStaticKey lastStaticKey;
    private static PanelKey lastPanelKey;
    private static IndicatorGlowKey lastIndicatorKey;

    private static ReceiverStaticKey staticKey(SpeakerFinish finish, int overlay) {
        ReceiverStaticKey last = lastStaticKey;
        if (last == null || last.finish() != finish || last.overlay() != overlay) {
            lastStaticKey = last = new ReceiverStaticKey(finish, overlay);
        }
        return last;
    }

    private static PanelKey panelKey(boolean playing, int loopMode, boolean shuffle, boolean locked, boolean signal,
                                     int volume, int overlay) {
        PanelKey last = lastPanelKey;
        if (last == null || last.playing() != playing || last.loopMode() != loopMode || last.shuffle() != shuffle
                || last.locked() != locked || last.signal() != signal || last.volume() != volume
                || last.overlay() != overlay) {
            lastPanelKey = last = new PanelKey(playing, loopMode, shuffle, locked, signal, volume, overlay);
        }
        return last;
    }

    private static IndicatorGlowKey indicatorKey(boolean playing, boolean loop, boolean shuffle, boolean locked,
                                                 boolean signal, int volume, int overlay) {
        IndicatorGlowKey last = lastIndicatorKey;
        if (last == null || last.playing() != playing || last.loop() != loop || last.shuffle() != shuffle
                || last.locked() != locked || last.signal() != signal || last.volume() != volume
                || last.overlay() != overlay) {
            lastIndicatorKey = last = new IndicatorGlowKey(playing, loop, shuffle, locked, signal, volume, overlay);
        }
        return last;
    }

    private static void buildStatic(PoseStack scratch, GeometrySink sink, ReceiverStaticKey key, int light) {
        renderReceiverStatic(key.finish(), sink, light, key.overlay());
    }

    private static void renderReceiverStatic(SpeakerFinish finish,
                                             GeometrySink sink, int light, int overlay) {
        if (!finish.isTransparent()) {
            renderCheeks(finish, sink, light, overlay);
        }
        sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                AmplifierChassisRenderer.render(pose, consumer, light, overlay)));
    }

    private static void renderCheeks(SpeakerFinish finish,
                                     GeometrySink sink, int light, int overlay) {
        CabinetRenderer.renderCheek(finish, 0f, 0f, 1f, 1f, 6.8f, 15f, true, sink, light, overlay);
        CabinetRenderer.renderCheek(finish, 15f, 0f, 1f, 16f, 6.8f, 15f, false, sink, light, overlay);
    }

    void draw(ReceiverBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                      GeometrySink sink, int rawLight, int packedOverlay,
                      DrawTarget target) {
        // Whole light levels: bakes are kept per level, so the live parts are lit to match them.
        int packedLight = PackedLight.whole(rawLight);
        BlockState state = blockEntity.getBlockState();
        if (!(state.getBlock() instanceof ReceiverBlock)) return;

        poseStack.pushPose();

        poseStack.translate(0.5D, 0.5D, 0.5D);
        int rotation = state.getValue(ReceiverBlock.ROTATION);
        float baseYaw = rotation * 360f / 16f;
        poseStack.mulPose(Axis.YP.rotationDegrees(baseYaw));
        poseStack.translate(-0.5D, -0.5D, -0.5D);

        BlockState baseState = state.setValue(ReceiverBlock.ROTATION, 0);

        sink.emitBlockModel(SoundstageRenderTypes.cutoutBlock(), baseState, packedLight, packedOverlay);

        float left = 0f;
        float right = 0f;
        ClientAudioReceiver receiver =
                blockEntity.getLevel() == null ? null : AudioDecoder.getReceiver(blockEntity.getBlockPos());
        if (receiver != null) {
            double audible = receiver.audibleSequenceThisFrame();
            left = Mth.clamp(receiver.sampleLeftLevel(audible), 0f, 1f);
            right = Mth.clamp(receiver.sampleRightLevel(audible), 0f, 1f);
        }

        poseStack.translate(0.5D, 0.5D, 0.5D);

        ReceiverStaticKey staticKey = staticKey(blockEntity.getFinish(), packedOverlay);
        StaticMesh.shared().render(staticKey, packedLight, poseStack, sink, staticKey,
                ReceiverBlockEntityRenderer::buildStatic);
        if (blockEntity.getFinish().isTransparent()) {
            renderCheeks(blockEntity.getFinish(), sink, packedLight, packedOverlay);
        }
        final ClientAudioReceiver receiverRef = receiver;
        final float leftLevel = left;
        final float rightLevel = right;
        final boolean signal = receiverRef != null && receiverRef.receiving();
        PanelKey panel = panelKey(blockEntity.isPlaying(), blockEntity.getLoopMode(), blockEntity.isShuffle(),
                blockEntity.isLocked(), signal, blockEntity.getVolume(), packedOverlay);
        PANEL_MESH.render(panel, packedLight, poseStack, sink, panel, panelBuilder);

        renderNeedles(poseStack, sink, leftLevel, rightLevel, packedLight, packedOverlay);

        boolean glassFirst = glassUnderLight();
        if (glassFirst) renderTubeGlass(poseStack, sink, packedLight, packedOverlay);
        renderIndicatorGlow(poseStack, sink, blockEntity, signal, packedOverlay);
        renderMeterBacklight(poseStack, sink, packedOverlay);
        renderTubeGlow(poseStack, sink, blockEntity, baseYaw, packedOverlay);

        target.endBatch(SoundstageRenderTypes.cutoutBlock());
        target.endBatch(SoundstageRenderTypes.eyes(LED_TEXTURE));
        target.endBatch(SoundstageRenderTypes.eyes(HALO_TEXTURE));

        if (!glassFirst) {
            renderTubeGlass(poseStack, sink, packedLight, packedOverlay);
        }

        poseStack.popPose();
    }

    // The glows lie inside the tube glass, but over it where the glass goes down first.
    private static BlendLayer glowLayer() {
        return glassUnderLight() ? BlendLayer.OVER : BlendLayer.UNDER;
    }

    private static boolean glassUnderLight() {
        //? if >=1.21.11 {
        /*return IrisCompat.isShaderPackInUse();
        *///?} else {
        return false;
        //?}
    }

    // Builders made once per renderer, each reading its bake's key, so a frame that finds the bake makes nothing.
    private final StaticMesh.Builder<PanelKey> panelBuilder = (scratch, sink, panel, light) ->
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                    renderPanel(pose, consumer, panel, light, panel.overlay())));

    private final StaticMesh.Builder<NeedleKey> needleBuilder = (scratch, sink, key, light) ->
            sink.emit(AtlasSprites.CUTOUT, AtlasSprites.white((pose, consumer) ->
                    bakeNeedle(pose, consumer, light, key.overlay())));

    private final StaticMesh.Builder<IndicatorGlowKey> indicatorBuilder = (scratch, sink, key, light) ->
            sink.emit(SoundstageRenderTypes.eyes(HALO_TEXTURE), (pose, glow) ->
                    indicatorGlow(pose, glow, key, light));

    private final StaticMesh.Builder<GlowKey> meterBacklightBuilder = (scratch, sink, key, light) ->
            sink.emit(SoundstageRenderTypes.eyes(HALO_TEXTURE), (pose, glow) ->
                    meterBacklight(pose, glow, light, key.overlay()));

    private final StaticMesh.Builder<GlowKey> poolBuilder = (scratch, sink, key, light) ->
            sink.emit(SoundstageRenderTypes.eyes(HALO_TEXTURE), (pose, poolBuffer) ->
                    pools(pose, poolBuffer, units(POOL_HALF), light, key.overlay()));

    private final StaticMesh.Builder<GlowKey> haloBuilder = (scratch, sink, key, light) ->
            sink.emit(SoundstageRenderTypes.eyes(HALO_TEXTURE), (pose, haloBuffer) ->
                    quad(pose, haloBuffer, units(HALO_HALF_WIDTH), units(HALO_HALF_HEIGHT),
                            255, 255, 255, 255, light, key.overlay()));

    private static void buildBacklight(PoseStack scratch, GeometrySink sink, BacklightKey key, int light) {
        sink.emit(SoundstageRenderTypes.eyes(LED_TEXTURE), (pose, consumer) ->
                AmplifierChassisRenderer.backlight(pose, consumer, FILAMENT_BOTTOM, FILAMENT_TOP,
                        FILAMENT_RADIUS, 255, 255, 255, light, key.overlay()));
    }

    private static void buildGlass(PoseStack scratch, GeometrySink sink, GlassKey key, int light) {
        sink.emit(SoundstageRenderTypes.glass(TUBE_TEXTURE), (pose, consumer) ->
                AmplifierChassisRenderer.glass(pose, consumer, light, key.overlay()));
    }

    private void renderPanel(PoseStack.Pose pose, VertexConsumer consumer, PanelKey panel,
                             int packedLight, int packedOverlay) {
        renderButton(pose, consumer, 0, panel.playing(), packedLight, packedOverlay);
        renderButton(pose, consumer, 1, panel.loopMode() != 0, packedLight, packedOverlay);
        renderButton(pose, consumer, 2, panel.shuffle(), packedLight, packedOverlay);
        renderButton(pose, consumer, 3, panel.locked(), packedLight, packedOverlay);
        renderSignalLamp(pose, consumer, panel.signal(), packedLight, packedOverlay);
        renderMeterPivotCap(pose, consumer, LEFT_METER_X, packedLight, packedOverlay);
        renderMeterPivotCap(pose, consumer, RIGHT_METER_X, packedLight, packedOverlay);
        renderVolumeKnob(pose, consumer, panel.volume() / (float) IAudioReceiver.MAX_VOLUME,
                packedLight, packedOverlay);
    }

    private void renderMeterPivotCap(PoseStack.Pose pose, VertexConsumer consumer, float meterXPx,
                                     int packedLight, int packedOverlay) {
        float x = faceX(meterXPx + METER_W / 2f);
        float y = faceY(NEEDLE_PIVOT_Y_PX);
        Mesh.emitOffsetDisc(pose, consumer, x, y, pxLength(3.4f), NEEDLE_Z - 0.001f, 0x1D1F22, -1,
                packedLight, packedOverlay);
        Mesh.emitOffsetDisc(pose, consumer, x, y, pxLength(2.0f), NEEDLE_Z - 0.002f, 0x35393F, -1,
                packedLight, packedOverlay);
    }

    private record PanelKey(boolean playing, int loopMode, boolean shuffle, boolean locked,
                            boolean signal, int volume, int overlay) {}

    private static final StaticMesh PANEL_MESH = new StaticMesh();
    private static final StaticMesh NEEDLE_MESH = new StaticMesh();

    private void renderVolumeKnob(PoseStack.Pose pose, VertexConsumer consumer, float volume,
                                  int light, int overlay) {
        float cx = faceX(KNOB_X_PX), cy = faceY(KNOB_Y_PX), r = pxLength(KNOB_RADIUS_PX);
        float collarR = r * 1.07f;
        float collarFrontZ = KNOB_BACK_Z - 0.012f;
        Mesh.emitOffsetCylinderShell(pose, consumer, cx, cy, collarR, collarFrontZ, KNOB_BACK_Z,
                0x747B84, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, cx, cy, collarR, collarFrontZ, 0x8E96A0, -1, light, overlay);
        int ribs = 24;
        Vector3f n0 = new Vector3f();
        Vector3f n1 = new Vector3f();
        for (int i = 0; i < ribs; i++) {
            float a0 = (float) (Math.PI * 2 * i / ribs), a1 = (float) (Math.PI * 2 * (i + 1) / ribs);
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            int rgb = (i & 1) == 0 ? 0x3A3E45 : 0x282B30;
            pose.transformNormal(c0, s0, 0f, n0);
            pose.transformNormal(c1, s1, 0f, n1);
            Mesh.addTintedVertex(consumer, pose, cx + c0 * r, cy + s0 * r, KNOB_BACK_Z, 0, 1, rgb, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, cx + c0 * r, cy + s0 * r, KNOB_FRONT_Z, 0, 0, rgb, 255,
                    n0.x(), n0.y(), n0.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, cx + c1 * r, cy + s1 * r, KNOB_FRONT_Z, 1, 0, rgb, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
            Mesh.addTintedVertex(consumer, pose, cx + c1 * r, cy + s1 * r, KNOB_BACK_Z, 1, 1, rgb, 255,
                    n1.x(), n1.y(), n1.z(), light, overlay);
        }
        Mesh.emitOffsetDisc(pose, consumer, cx, cy, r, KNOB_FRONT_Z, 0x454A52, -1, light, overlay);
        Mesh.emitOffsetDisc(pose, consumer, cx, cy, r * 0.78f, KNOB_FRONT_Z - 0.002f, 0x2E3138, -1, light, overlay);

        float[] sweep = KnobSweep.direction(volume);
        float dirX = sweep[0], dirY = -sweep[1];
        float x0 = faceX(KNOB_X_PX + dirX * KNOB_RADIUS_PX * 0.25f);
        float y0 = faceY(KNOB_Y_PX + dirY * KNOB_RADIUS_PX * 0.25f);
        float x1 = faceX(KNOB_X_PX + dirX * KNOB_RADIUS_PX * 0.92f);
        float y1 = faceY(KNOB_Y_PX + dirY * KNOB_RADIUS_PX * 0.92f);
        float dx = x1 - x0, dy = y1 - y0, len = Mth.sqrt(dx * dx + dy * dy);
        float px = -dy / len * pxLength(1.4f), py = dx / len * pxLength(1.4f);
        float z = KNOB_FRONT_Z - 0.004f;
        int lit = RenderLight.FULL_BRIGHT;
        emitAt(pose, consumer, x0 + px, y0 + py, z, 0x6C, 0xFF, 0x7A, lit, overlay);
        emitAt(pose, consumer, x0 - px, y0 - py, z, 0x6C, 0xFF, 0x7A, lit, overlay);
        emitAt(pose, consumer, x1 - px, y1 - py, z, 0x6C, 0xFF, 0x7A, lit, overlay);
        emitAt(pose, consumer, x1 + px, y1 + py, z, 0x6C, 0xFF, 0x7A, lit, overlay);
    }

    private record NeedleKey(int overlay) {}

    private static final OverlayKeys<NeedleKey> NEEDLE_KEYS = new OverlayKeys<>(NeedleKey::new);

    // One needle baked along +X from its pivot; each meter draws that bake turned to its level.
    private void renderNeedles(PoseStack poseStack, GeometrySink sink, float leftLevel, float rightLevel,
                               int packedLight, int packedOverlay) {
        NeedleKey key = NEEDLE_KEYS.of(packedOverlay);
        renderNeedle(poseStack, sink, key, needleBuilder, LEFT_METER_X, leftLevel, packedLight);
        renderNeedle(poseStack, sink, key, needleBuilder, RIGHT_METER_X, rightLevel, packedLight);
    }

    private static void renderNeedle(PoseStack poseStack, GeometrySink sink, NeedleKey key,
                                     StaticMesh.Builder<NeedleKey> builder, float meterXPx, float level,
                                     int packedLight) {
        float angle = (float) Math.toRadians(SWEEP_REST_DEG + level * (SWEEP_FULL_DEG - SWEEP_REST_DEG));
        poseStack.pushPose();
        poseStack.translate(faceX(meterXPx + METER_W / 2f), faceY(NEEDLE_PIVOT_Y_PX), 0f);
        // The art runs against the block's X and Y, so an art turn is that turn plus a half; only positions turn, as
        // the needle's normals face out of the face, so it keeps the receiver's normal matrix and shares its turn.
        poseStack.last().pose().rotateZ(angle + (float) Math.PI);
        NEEDLE_MESH.render(key, packedLight, poseStack, sink, key, builder);
        poseStack.popPose();
    }

    private void bakeNeedle(PoseStack.Pose pose, VertexConsumer consumer, int packedLight, int packedOverlay) {
        float length = pxLength(NEEDLE_RADIUS_PX);
        float basis = pxLength(NEEDLE_WIDTH_PIVOT_PX) / 2f;
        float tip = pxLength(NEEDLE_WIDTH_TIP_PX) / 2f;
        emit(pose, consumer, 0f, basis, packedLight, packedOverlay);
        emit(pose, consumer, 0f, -basis, packedLight, packedOverlay);
        emit(pose, consumer, length, -tip, packedLight, packedOverlay);
        emit(pose, consumer, length, tip, packedLight, packedOverlay);
    }

    private void renderButton(PoseStack.Pose pose, VertexConsumer consumer, int index, boolean pressed,
                              int packedLight, int packedOverlay) {
        float leftPx = BUTTON_FIRST_X_PX + index * BUTTON_PITCH_PX;
        float xa = faceX(leftPx + BUTTON_W_PX), xb = faceX(leftPx);
        float ya = faceY(BUTTON_TOP_PX + BUTTON_H_PX), yb = faceY(BUTTON_TOP_PX);
        float slot = pxLength(1.2f);
        float front = FACE_Z - units(pressed ? KEY_IN_UNITS : KEY_OUT_UNITS);

        Mesh.emitQuad(pose, consumer, xa - slot, ya - slot, FACE_Z - 0.001f, xa - slot, yb + slot, FACE_Z - 0.001f,
                xb + slot, yb + slot, FACE_Z - 0.001f, xb + slot, ya - slot, FACE_Z - 0.001f,
                0x151618, 255, 0, 0, -1, packedLight, packedOverlay);
        Mesh.emitBox(pose, consumer, xa, ya, front, xb, yb, FACE_Z, pressed ? 0x5E6368 : 0x8C9197,
                packedLight, packedOverlay);
        float bevel = pxLength(0.8f);
        Mesh.emitQuad(pose, consumer, xa + bevel, ya + bevel, front - 0.001f, xa + bevel, yb - bevel, front - 0.001f,
                xb - bevel, yb - bevel, front - 0.001f, xb - bevel, ya + bevel, front - 0.001f,
                pressed ? 0x9A9FA4 : 0xD6DADE, 255, 0, 0, -1, packedLight, packedOverlay);

        float ledX = (xa + xb) / 2f, ledY = yb - pxLength(2.2f), ledHalfX = pxLength(1.6f), ledHalfY = pxLength(0.8f);
        int led = pressed ? 0x6CFF7A : 0x24402A;
        Mesh.emitQuad(pose, consumer, ledX - ledHalfX, ledY - ledHalfY, front - 0.002f, ledX - ledHalfX,
                ledY + ledHalfY, front - 0.002f,
                ledX + ledHalfX, ledY + ledHalfY, front - 0.002f, ledX + ledHalfX, ledY - ledHalfY, front - 0.002f,
                led, 255, 0, 0, -1, pressed ? RenderLight.FULL_BRIGHT : packedLight, packedOverlay);
    }

    private void renderIndicatorGlow(PoseStack poseStack, GeometrySink sink,
                                     ReceiverBlockEntity blockEntity,
                                     boolean signal, int packedOverlay) {
        boolean playing = blockEntity.isPlaying();
        boolean loop = blockEntity.getLoopMode() != 0;
        boolean shuffle = blockEntity.isShuffle();
        boolean locked = blockEntity.isLocked();
        int volume = blockEntity.getVolume();
        IndicatorGlowKey key = indicatorKey(playing, loop, shuffle, locked, signal, volume, packedOverlay);
        StaticMesh.shared().renderBlended(glowLayer(), key, RenderLight.FULL_BRIGHT, poseStack, sink, key,
                indicatorBuilder);
    }

    private void indicatorGlow(PoseStack.Pose pose, VertexConsumer glow, IndicatorGlowKey key, int light) {
        boolean[] latched = {key.playing(), key.loop(), key.shuffle(), key.locked()};
        float zBtn = FACE_Z - units(KEY_IN_UNITS) - 0.004f;
        for (int index = 0; index < latched.length; index++) {
            if (!latched[index]) continue;
            float leftPx = BUTTON_FIRST_X_PX + index * BUTTON_PITCH_PX;
            float x = (faceX(leftPx + BUTTON_W_PX) + faceX(leftPx)) / 2f;
            float y = faceY(BUTTON_TOP_PX) - pxLength(2.2f);
            frontQuad(pose, glow, x, y, zBtn, pxLength(BUTTON_GLOW_PX),
                    pxLength(BUTTON_GLOW_PX * 0.68f), 0x4C, 0xC8, 0x58, 255, light, key.overlay());
        }
        float[] sweep = KnobSweep.direction(key.volume() / (float) IAudioReceiver.MAX_VOLUME);
        float stripeX = faceX(KNOB_X_PX + sweep[0] * KNOB_RADIUS_PX * 0.6f);
        float stripeY = faceY(KNOB_Y_PX - sweep[1] * KNOB_RADIUS_PX * 0.6f);
        frontQuad(pose, glow, stripeX, stripeY, KNOB_FRONT_Z - 0.008f, pxLength(KNOB_GLOW_PX),
                pxLength(KNOB_GLOW_PX), 0x3A, 0xA8, 0x48, 255, light, key.overlay());
        if (key.signal()) {
            float cx = faceX(BUTTON_FIRST_X_PX + 4 * BUTTON_PITCH_PX + BUTTON_W_PX / 2f);
            float cy = faceY(BUTTON_TOP_PX + BUTTON_H_PX / 2f);
            frontQuad(pose, glow, cx, cy, FACE_Z - units(0.25f) - 0.004f, pxLength(SIGNAL_GLOW_PX),
                    pxLength(SIGNAL_GLOW_PX), 0xE0, 0x90, 0x30, 255, light, key.overlay());
        }
    }

    private void renderMeterBacklight(PoseStack poseStack, GeometrySink sink, int packedOverlay) {
        GlowKey key = GLOW_KEYS.of(packedOverlay);
        METER_BACKLIGHT_MESH.renderBlended(glowLayer(), key, RenderLight.FULL_BRIGHT, poseStack, sink, key,
                meterBacklightBuilder);
    }

    private void meterBacklight(PoseStack.Pose pose, VertexConsumer glow, int light, int overlay) {
        float halfW = pxLength(METER_W * 0.45f);
        float halfH = pxLength(METER_H * 0.43f);
        for (float meterX : new float[]{LEFT_METER_X, RIGHT_METER_X}) {
            float cx = faceX(meterX + METER_W / 2f), cy = faceY(METER_Y + METER_H * 0.47f);
            frontQuadUv(pose, glow, cx, cy, METER_BACKLIGHT_Z, halfW, halfH, 0.16f, 0.84f,
                    METER_LAMP_R, METER_LAMP_G, METER_LAMP_B, 255, light, overlay);
        }
    }

    private static final float METER_BACKLIGHT_Z = at(0.96f);
    private static final int METER_LAMP_R = 0x6A, METER_LAMP_G = 0x4A, METER_LAMP_B = 0x20;

    private static final float BUTTON_GLOW_PX = 5.4f;
    private static final float KNOB_GLOW_PX = 5.6f;
    private static final float SIGNAL_GLOW_PX = 7.6f;

    private void renderSignalLamp(PoseStack.Pose pose, VertexConsumer consumer, boolean signal,
                                  int packedLight, int packedOverlay) {
        float cx = faceX(BUTTON_FIRST_X_PX + 4 * BUTTON_PITCH_PX + BUTTON_W_PX / 2f);
        float cy = faceY(BUTTON_TOP_PX + BUTTON_H_PX / 2f);
        float lensFront = FACE_Z - units(0.25f);
        Mesh.emitOffsetDisc(pose, consumer, cx, cy, pxLength(5.2f), FACE_Z - 0.001f, 0x121314, -1, packedLight,
                packedOverlay);
        Mesh.emitOffsetCylinderShell(pose, consumer, cx, cy, pxLength(3.6f), lensFront, FACE_Z,
                0x2A2B2D, packedLight, packedOverlay);
        int lens = signal ? 0xFFB347 : 0x4A3A26;
        int light = signal ? RenderLight.FULL_BRIGHT : packedLight;
        Mesh.emitOffsetDisc(pose, consumer, cx, cy, pxLength(3.6f), lensFront, lens, -1, light, packedOverlay);
        Mesh.emitOffsetDisc(pose, consumer, cx - pxLength(1.0f), cy + pxLength(1.0f), pxLength(1.0f),
                lensFront - 0.001f, signal ? 0xFFE6B8 : 0x6B5A44, -1, light, packedOverlay);
    }

    private void renderTubeGlow(PoseStack poseStack, GeometrySink sink,
                                ReceiverBlockEntity blockEntity, float baseYaw, int packedOverlay) {
        float glow = Mth.clamp(blockEntity.tubeGlow(), 0f, 1f);
        if (glow <= 0f) return;

        float core = glow * BACKLIGHT_GAIN;
        BacklightKey backlightKey = BACKLIGHT_KEYS.of(packedOverlay);
        BACKLIGHT_MESH.renderBlended(glowLayer(), backlightKey, RenderLight.FULL_BRIGHT,
                scale(GLOW_R, core) / 255f, scale(GLOW_G, core) / 255f, scale(GLOW_B, core) / 255f,
                poseStack, sink, backlightKey, ReceiverBlockEntityRenderer::buildBacklight);

        GlowKey glowKey = GLOW_KEYS.of(packedOverlay);
        float pool = glow * POOL_GAIN;
        int pr = scale(GLOW_R, pool), pg = scale(GLOW_G, pool), pb = scale(GLOW_B, pool);
        POOL_MESH.renderBlended(glowLayer(), glowKey, RenderLight.FULL_BRIGHT,
                pr / 255f, pg / 255f, pb / 255f, poseStack, sink, glowKey, poolBuilder);

        float halo = glow * HALO_GAIN;
        var camera = Cameras.facing();
        for (float centerX : AmplifierChassisRenderer.TUBE_CENTERS_X) {
            poseStack.pushPose();
            poseStack.translate(at(centerX), at(HALO_CENTER_Y), at(AmplifierChassisRenderer.TUBE_CENTER_Z));
            poseStack.mulPose(Axis.YP.rotationDegrees(-baseYaw));
            poseStack.mulPose(camera);
            //? if <1.21 {
            /*poseStack.mulPose(Axis.YP.rotationDegrees(180f));
            *///?}
            int hr = scale(GLOW_R, halo), hg = scale(GLOW_G, halo), hb = scale(GLOW_B, halo);
            HALO_MESH.renderBlended(glowLayer(), glowKey, RenderLight.FULL_BRIGHT,
                    hr / 255f, hg / 255f, hb / 255f, poseStack, sink, glowKey, haloBuilder);
            poseStack.popPose();
        }
    }

    private static int scale(int channel, float gain) {
        return Mth.clamp((int) (channel * gain), 0, 255);
    }

    private void renderTubeGlass(PoseStack poseStack, GeometrySink sink, int packedLight, int packedOverlay) {
        GlassKey key = GLASS_KEYS.of(packedOverlay);
        StaticMesh.shared().renderBlended(BlendLayer.SHELL, key, packedLight, poseStack, sink, key,
                ReceiverBlockEntityRenderer::buildGlass);
    }

    // The four pools lie flat at one height, so one bake draws them all.
    private void pools(PoseStack.Pose pose, VertexConsumer consumer, float half, int light, int overlay) {
        float y = at(POOL_HEIGHT);
        float z = at(AmplifierChassisRenderer.TUBE_CENTER_Z);
        for (float centerX : AmplifierChassisRenderer.TUBE_CENTERS_X) {
            float x = at(centerX);
            poolVertex(pose, consumer, x - half, y, z - half, 0f, 1f, light, overlay);
            poolVertex(pose, consumer, x + half, y, z - half, 1f, 1f, light, overlay);
            poolVertex(pose, consumer, x + half, y, z + half, 1f, 0f, light, overlay);
            poolVertex(pose, consumer, x - half, y, z + half, 0f, 0f, light, overlay);
        }
    }

    private void poolVertex(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z, float u, float v,
                            int light, int overlay) {
        consumer.addVertex(pose.pose(), x, y, z).setColor(255, 255, 255, 255).setUv(u, v).setOverlay(overlay)
                .setLight(light);
        Mesh.applyNormal(consumer, pose, 0, 1, 0);
    }

    private void frontQuad(PoseStack.Pose pose, VertexConsumer consumer, float cx, float cy, float z,
                           float halfWidth, float halfHeight, int r, int g, int b, int alpha,
                           int light, int overlay) {
        frontQuadUv(pose, consumer, cx, cy, z, halfWidth, halfHeight, 0f, 1f, r, g, b, alpha, light, overlay);
    }

    private void frontQuadUv(PoseStack.Pose pose, VertexConsumer consumer, float cx, float cy, float z,
                             float halfWidth, float halfHeight, float uvMin, float uvMax,
                             int r, int g, int b, int alpha, int light, int overlay) {
        glowVertex(pose, consumer, cx + halfWidth, cy - halfHeight, z, uvMin, uvMax, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, cx - halfWidth, cy - halfHeight, z, uvMax, uvMax, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, cx - halfWidth, cy + halfHeight, z, uvMax, uvMin, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, cx + halfWidth, cy + halfHeight, z, uvMin, uvMin, r, g, b, alpha, light, overlay);
    }

    private void quad(PoseStack.Pose pose, VertexConsumer consumer, float halfWidth, float halfHeight,
                      int r, int g, int b, int alpha, int light, int overlay) {
        glowVertex(pose, consumer, -halfWidth, -halfHeight, 0f, 0f, 1f, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, halfWidth, -halfHeight, 0f, 1f, 1f, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, halfWidth, halfHeight, 0f, 1f, 0f, r, g, b, alpha, light, overlay);
        glowVertex(pose, consumer, -halfWidth, halfHeight, 0f, 0f, 0f, r, g, b, alpha, light, overlay);
    }

    private void glowVertex(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z,
                            float u, float v, int r, int g, int b, int alpha, int light, int overlay) {
        consumer.addVertex(pose.pose(), x, y, z)
                .setColor(r, g, b, alpha)
                .setUv(u, v)
                .setOverlay(overlay)
                .setLight(light)
                ;
                Mesh.applyNormal(consumer, pose, 0, 0, -1);
    }

    private void emitAt(PoseStack.Pose pose, VertexConsumer consumer, float x, float y, float z,
                        int r, int g, int b, int packedLight, int packedOverlay) {
        consumer.addVertex(pose.pose(), x, y, z)
                .setColor(r, g, b, 255)
                .setUv(0.5f, 0.5f)
                .setOverlay(packedOverlay)
                .setLight(packedLight)
                ;
                Mesh.applyNormal(consumer, pose, 0, 0, -1);
    }

    private void emit(PoseStack.Pose pose, VertexConsumer consumer, float x, float y,
                      int packedLight, int packedOverlay) {
        consumer.addVertex(pose.pose(), x, y, NEEDLE_Z)
                .setColor(NEEDLE_R, NEEDLE_G, NEEDLE_B, 255)
                .setUv(0.5f, 0.5f)
                .setOverlay(packedOverlay)
                .setLight(packedLight)
                ;
                Mesh.applyNormal(consumer, pose, 0, 0, -1);
    }
}
