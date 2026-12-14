package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.speaker.AbstractSpeakerBlock;
import com.nachtraben.soundstage.block.speaker.BlockRun;
import com.nachtraben.soundstage.block.speaker.SpeakerAim;
import com.nachtraben.soundstage.block.speaker.SpeakerBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.block.speaker.SpeakerKind;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.audio.ClientSpeaker;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.DrawnCones;
import com.nachtraben.soundstage.core.FrameRateEstimate;
import com.nachtraben.soundstage.core.PackedLight;
import com.nachtraben.soundstage.core.SpeakerAcoustics;
import com.nachtraben.soundstage.core.SpeakerGeometry;
import com.nachtraben.soundstage.core.WooferKinematics;
import dev.armadeus.armalib.render.ArmaBlockEntityRenderer;
import dev.armadeus.armalib.render.Cameras;
import dev.armadeus.armalib.render.DrawTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;

public class SpeakerBlockEntityRenderer<T extends SpeakerBlockEntity> extends ArmaBlockEntityRenderer<T> {
    private static final int PEAK_HOLD_FRAMES = 12;

    static void renderDockedSoundbar(float widthPx, SpeakerFinish finish, boolean grille, BlockPos receiverPos,
                                     BlockPos dockPos, BlockPos drawnAt, PoseStack poseStack, GeometrySink sink,
                                     int rawLight, int overlay) {
        int light = PackedLight.whole(rawLight);
        CabinetDesign design = CabinetDesign.dockedSoundbar(widthPx);
        boolean clear = finish.isTransparent();
        boolean showFrontDrivers = clear || !grille;
        CabinetMotion motion = CabinetMotion.of(design, SpeakerKind.SOUNDBAR.acoustics());
        float[] travel = dockedMotion(receiverPos, dockPos, showFrontDrivers, drawnAt, motion, TRAVEL) ? TRAVEL : null;
        if (travel == null) {
            CabinetIdleKey key = new CabinetIdleKey(design, finish, grille, false, false, showFrontDrivers, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, SpeakerBlockEntityRenderer::buildDockedIdle);
        } else {
            CabinetStaticKey key = new CabinetStaticKey(design, finish, grille, false, false, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key,
                    SpeakerBlockEntityRenderer::buildCabinetStatic);
            CabinetBody.renderDrivers(design, motion, travel, clear, true, poseStack, sink, light, overlay);
        }
        CabinetRenderer.renderClearShell(design.clearShell(), finish, poseStack, sink, light, overlay);
    }

    // From 1.21.11 the game asks without a block entity, so the kind it was registered for answers.
    private final boolean offScreen;

    public SpeakerBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this(context, null);
    }

    public SpeakerBlockEntityRenderer(BlockEntityRendererProvider.Context context, SpeakerKind kind) {
        this.offScreen = kind != null && kind.drawsBeyondBlock();
    }

    // Towers, soundbar groups and hangs draw outside their own block, so the game must not cull them with it.
    //? if >=1.21.11 {
    /*@Override
    public boolean shouldRenderOffScreen() {
        return offScreen;
    }
    *///?} else {
    @Override
    public boolean shouldRenderOffScreen(T blockEntity) {
        return blockEntity.kind().drawsBeyondBlock();
    }
    //?}

    //? if neoforge {
    @Override
    public AABB getRenderBoundingBox(T blockEntity) {
        AABB bounds = blockEntity.runBounds();
        return bounds != null ? bounds : super.getRenderBoundingBox(blockEntity);
    }
    //?}

    @Override
    public void render(T blockEntity, float partialTick, PoseStack poseStack, DrawTarget target, int light,
                       int overlay) {
        // The game draws a removed block entity until its section rebuilds; the block is gone, so draw nothing.
        if (blockEntity.isRemoved()) return;
        // Drawn beyond their block, these skip the game's own culling on Fabric, so the view's frustum decides.
        if (blockEntity.kind().drawsBeyondBlock() && ViewFrustum.outside(blockEntity.runBounds())) return;
        draw(blockEntity, poseStack, GeometrySinks.of(poseStack, target), light, overlay);
    }

    void draw(T blockEntity, PoseStack poseStack, GeometrySink sink, int rawLight, int packedOverlay) {
        // Whole light levels: bakes are kept per level, so the live parts are lit to match them.
        int packedLight = PackedLight.whole(rawLight);
        BlockState state = blockEntity.getBlockState();
        if (!(state.getBlock() instanceof AbstractSpeakerBlock)) return;
        poseStack.pushPose();

        SpeakerKind kind = blockEntity.kind();
        BlockRun.Place place = kind.runGroupSize() > 1 ? blockEntity.run() : BlockRun.SINGLE;
        // The look table routes the drawing: a kind with a look draws its cabinet, one without draws its own way.
        CabinetDesign design = CabinetDesign.designFor(kind, blockEntity.isMirrored(), place,
                blockEntity.getFinish().isTransparent());
        ClientAudioReceiver receiver =
                blockEntity.getReceiverPos() == null ? null : AudioDecoder.getReceiver(blockEntity.getReceiverPos());
        // The declared speaker, so one without a sound-engine voice still moves with what it would play.
        ClientSpeaker speaker = receiver == null ? null : receiver.speaker(blockEntity.getBlockPos());
        double audible = speaker == null ? 0.0 : receiver.audibleSequenceThisFrame();
        CabinetMotion motion = motionOf(design, blockEntity);
        float[] travel = motion != null && playbackMotion(blockEntity, state, speaker, audible, motion, TRAVEL)
                ? TRAVEL : null;
        boolean grille = state.getValue(AbstractSpeakerBlock.GRILLE);
        int rotation = state.getValue(AbstractSpeakerBlock.ROTATION);
        float baseYaw = rotation * 360f / 16f;

        if (design != null) {
            SpeakerBlockEntity aim = blockEntity.hangTop();
            SpeakerMount mount = AbstractSpeakerBlock.mountOf(state);
            float hinge = SpeakerAim.hingePitch(kind, mount, aim.getPitch());
            placeCabinet(design, kind.run().hangs(), mount, place, baseYaw, aim.getYawOffset(), hinge, poseStack);
            renderCabinet(design, blockEntity, aim, mount, hinge, place, grille,
                    motion, travel, poseStack, sink, packedLight, packedOverlay);
        } else if (blockEntity instanceof PartyBoxBlockEntity box) {
            poseStack.translate(0.5D, 0.5D, 0.5D);
            poseStack.mulPose(Axis.YP.rotationDegrees(baseYaw - blockEntity.getYawOffset()));
            poseStack.mulPose(Axis.XP.rotationDegrees(blockEntity.getPitch()));
            poseStack.translate(-0.5D, -0.5D, -0.5D);
            float level = playbackLevel(speaker, audible);
            float peak = playbackPeak(speaker, audible);
            float excursion = travel == null ? 0.0f
                    : CabinetMotion.drawn(travel[ClientSpeaker.MOTION_FRONT], motion.front[0]);
            PartyBoxRenderer.render(box, grille, excursion, level, peak,
                    poseStack, sink, packedLight, packedOverlay);
        }

        poseStack.popPose();
    }

    // Turns the block's frame to the cabinet's yaw, and a free-standing cabinet to its tilt.
    static void placeCabinet(CabinetDesign design, boolean hangs, SpeakerMount mount, BlockRun.Place place,
                             float baseYaw, float yawOffset, float hinge, PoseStack poseStack) {
        // A hung box is drawn in the top box's frame, so it starts there and follows the joints above it.
        int hangIndex = hangs ? place.index() : 0;
        if (hangIndex > 0) poseStack.translate(0.0D, hangIndex, 0.0D);
        boolean anchoredBracket = mount != SpeakerMount.FLOOR || design.hasAnchoredBase();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        if (mount == SpeakerMount.FLOOR) {
            poseStack.mulPose(Axis.YP.rotationDegrees(baseYaw - yawOffset));
            if (!anchoredBracket && hinge != 0f) poseStack.mulPose(Axis.XP.rotationDegrees(hinge));
        } else {
            poseStack.mulPose(Axis.YP.rotationDegrees(baseYaw));
        }
        poseStack.translate(-0.5D, -0.5D, -0.5D);
    }

    private record CabinetStaticKey(CabinetDesign design, SpeakerFinish finish, boolean grille,
                                    boolean hasAbove, boolean showBumper, int overlay) {}

    // Drivers says whether the idle bake holds the drivers at rest.
    private record CabinetIdleKey(CabinetDesign design, SpeakerFinish finish, boolean grille,
                                  boolean hasAbove, boolean showBumper, boolean drivers, int overlay) {}

    // Each bake is built from its key alone, so a frame that finds the bake makes no builder.
    private static void buildCabinetStatic(PoseStack scratch, GeometrySink sink, CabinetStaticKey key, int light) {
        key.design().trim().renderStatic(key.design(), key.finish(), key.grille(), key.hasAbove(), key.showBumper(),
                scratch, sink, light, key.overlay());
    }

    private static void buildCabinetIdle(PoseStack scratch, GeometrySink sink, CabinetIdleKey key, int light) {
        CabinetDesign design = key.design();
        CabinetTrim trim = design.trim();
        trim.renderStatic(design, key.finish(), key.grille(), key.hasAbove(), key.showBumper(), scratch, sink, light,
                key.overlay());
        if (key.drivers()) {
            boolean clear = key.finish().isTransparent();
            CabinetBody.renderDrivers(design, null, null, clear && trim.showsDriverInterior(), clear || !key.grille(),
                    scratch, sink, light, key.overlay());
        }
    }

    private static void buildDockedIdle(PoseStack scratch, GeometrySink sink, CabinetIdleKey key, int light) {
        CabinetDesign design = key.design();
        design.trim().renderStatic(design, key.finish(), key.grille(), false, false, scratch, sink, light,
                key.overlay());
        if (key.drivers()) {
            CabinetBody.renderDrivers(design, null, null, key.finish().isTransparent(), true, scratch, sink, light,
                    key.overlay());
        }
    }

    private static void renderCabinet(CabinetDesign design, SpeakerBlockEntity speaker, SpeakerBlockEntity aim,
                                      SpeakerMount mount, float hinge, BlockRun.Place place,
                                      boolean grille, CabinetMotion motion, float[] travel, PoseStack poseStack,
                                      GeometrySink sink, int light, int overlay) {
        BlockState state = speaker.getBlockState();
        boolean shownGrille = state.getBlock() instanceof AbstractSpeakerBlock
                ? state.getValue(AbstractSpeakerBlock.GRILLE) : grille;
        drawCabinet(design, speaker.kind().run().hangs(), speaker.getFinish(), shownGrille,
                speaker.kind().movesBehindGrille(), speaker.isPlaying(), mount, hinge, aim.getYawOffset(), place,
                motion, travel, poseStack, sink, light, overlay);
    }

    // Everything a cabinet draws in its placed frame: its mount, each element's bakes, its moving and live parts.
    static void drawCabinet(CabinetDesign design, boolean hangs, SpeakerFinish finish, boolean grille,
                            boolean movesBehindGrille, boolean playing, SpeakerMount mount, float hinge,
                            float yawOffset, BlockRun.Place place, CabinetMotion motion, float[] travel,
                            PoseStack poseStack, GeometrySink sink, int light, int overlay) {
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);

        boolean anchoredBracket = mount != SpeakerMount.FLOOR || design.hasAnchoredBase();
        CabinetTrim trim = design.trim();
        int hangIndex = hangs ? place.index() : 0;
        if (anchoredBracket) {
            if (hangIndex == 0) SpeakerMounts.renderMountBase(design, mount, poseStack, sink, light, overlay);
            poseStack.pushPose();
            SpeakerMounts.applyMountedPivot(design, mount, hinge, yawOffset, poseStack, sink, light, overlay);
        }

        int elements = trim.elementsPerBlock();
        for (int slot = 0; slot < elements; slot++) {
            int element = hangIndex * elements + slot;
            boolean showBumper = hangs && element == 0
                    && (place.length() > 1 || mount == SpeakerMount.CEILING);
            poseStack.pushPose();
            SpeakerRunPose.applyHang(poseStack, element);
            renderElement(design, finish, grille, movesBehindGrille, playing, motion, travel, element > 0,
                    showBumper, poseStack, sink, light, overlay);
            poseStack.popPose();
        }

        if (anchoredBracket) {
            poseStack.popPose();
        }
        poseStack.popPose();
    }

    private static void renderElement(CabinetDesign design, SpeakerFinish finish, boolean elemGrille,
                                      boolean movesBehindGrille, boolean playing, CabinetMotion motion,
                                      float[] travel, boolean hasAbove, boolean showBumper, PoseStack poseStack,
                                      GeometrySink sink, int light, int overlay) {
        CabinetTrim trim = design.trim();
        boolean clear = finish.isTransparent();
        boolean driverInterior = clear && trim.showsDriverInterior();
        boolean showFrontDrivers = clear || !elemGrille;
        // What moves is drawn only where it can be seen: an inner driver only through a see-through casing.
        boolean showAnyMoving = trim.showsMovingParts() && ((showFrontDrivers && design.movesAtFront())
                || (driverInterior && design.throatDriver() != null) || movesBehindGrille);

        if (travel == null || !showAnyMoving) {
            CabinetIdleKey key = new CabinetIdleKey(design, finish, elemGrille, hasAbove, showBumper, showAnyMoving,
                    overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key, SpeakerBlockEntityRenderer::buildCabinetIdle);
        } else {
            CabinetStaticKey key = new CabinetStaticKey(design, finish, elemGrille, hasAbove, showBumper, overlay);
            StaticMesh.shared().render(key, light, poseStack, sink, key,
                    SpeakerBlockEntityRenderer::buildCabinetStatic);
            CabinetBody.renderDrivers(design, motion, travel, driverInterior, showFrontDrivers, poseStack, sink,
                    light, overlay);
        }

        CabinetRenderer.renderClearShell(design.clearShell(), finish, poseStack, sink, light, overlay);
        trim.renderLive(playing, sink, overlay);
    }

    // Render thread only: the drawn speaker's travels this frame, in ClientSpeaker's MOTION_ order.
    private static final float[] TRAVEL = new float[ClientSpeaker.MOTION_VALUES];

    private static @Nullable CabinetMotion motionOf(@Nullable CabinetDesign design, SpeakerBlockEntity blockEntity) {
        SpeakerAcoustics acoustics = blockEntity.kind().acoustics();
        if (acoustics == null) return null;
        if (design != null) return CabinetMotion.of(design, acoustics);
        return blockEntity instanceof PartyBoxBlockEntity
                ? CabinetMotion.single(SpeakerGeometry.PARTY_BOX_WOOFER_WIDTH_PX, acoustics) : null;
    }

    // The last drawn level's field of view, zoom and speed included; render thread only.
    private static double drawnTanHalfFov = Double.NaN;

    public static void levelDrawn(Matrix4fc projection) {
        drawnTanHalfFov = DrawnCones.tanHalfFov(projection.m01(), projection.m11(), projection.m21());
    }

    // A cone whose whole stroke would span under about half a pixel from here rests, so its motion is not worked out.
    private static boolean motionReadable(BlockPos drawnAt, double strokeBlocks) {
        Camera camera = Cameras.main();
        if (camera == null) return true;
        Minecraft minecraft = Minecraft.getInstance();
        double distance = Math.sqrt(drawnAt.distToCenterSqr(Cameras.position(camera)));
        double tanHalfFov = drawnTanHalfFov;
        if (!(tanHalfFov > 0.0)) tanHalfFov = Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0);
        return DrawnCones.readable(strokeBlocks, distance, tanHalfFov, minecraft.getWindow().getHeight());
    }

    private static final FrameRateEstimate FRAME_RATE = new FrameRateEstimate();

    // Measured from real frame times, once per drawn frame, whichever speaker draws first.
    private static double framesPerSecond() {
        return FRAME_RATE.update(ClientAudioReceiver.renderFrame(), System.nanoTime());
    }

    // Every cone's travels, the docked bar's too, held by its suspension at the player's gain, or none unless they show
    // and their stroke can be seen from here. Whether any part then moves enough to draw.
    private static boolean motion(@Nullable ClientSpeaker speaker, double audible, boolean shows, BlockPos drawnAt,
                                  CabinetMotion motion, float[] travel) {
        travel[ClientSpeaker.MOTION_FRONT] = 0f;
        travel[ClientSpeaker.MOTION_REAR] = 0f;
        travel[ClientSpeaker.MOTION_RADIATOR] = 0f;
        if (speaker != null && shows && motionReadable(drawnAt, motion.strokeBlocks)) {
            double fps = SoundstageAppearance.get().smoothUnshownMotion() ? framesPerSecond()
                    : Double.POSITIVE_INFINITY;
            speaker.visibleMotion(audible, fps, motion.rearDelayFrames, travel);
            float gain = SoundstageAppearance.get().driverExcursionGain();
            for (int i = 0; i < ClientSpeaker.MOTION_VALUES; i++) {
                travel[i] = WooferKinematics.heldTravel(travel[i]) * gain;
            }
        }
        return motion.moving(travel);
    }

    private static boolean dockedMotion(BlockPos receiverPos, BlockPos dockPos, boolean shows, BlockPos drawnAt,
                                        CabinetMotion motion, float[] travel) {
        ClientAudioReceiver receiver = receiverPos == null || dockPos == null ? null
                : AudioDecoder.getReceiver(receiverPos);
        ClientSpeaker speaker = receiver == null ? null : receiver.speaker(dockPos);
        double audible = speaker == null ? 0.0 : receiver.audibleSequenceThisFrame();
        return motion(speaker, audible, shows, drawnAt, motion, travel);
    }

    private static boolean playbackMotion(SpeakerBlockEntity blockEntity, BlockState state,
                                          @Nullable ClientSpeaker speaker, double audible, CabinetMotion motion,
                                          float[] travel) {
        boolean visible = blockEntity.getFinish().isTransparent()
                || !state.getValue(AbstractSpeakerBlock.GRILLE)
                || blockEntity.kind().movesBehindGrille();
        return motion(speaker, audible, visible, blockEntity.getBlockPos(), motion, travel);
    }

    private static float playbackLevel(@Nullable ClientSpeaker speaker, double audible) {
        return speaker == null ? 0.0f : Mth.clamp(speaker.sampleLevel(audible), 0.0f, 1.0f);
    }

    private static float playbackPeak(@Nullable ClientSpeaker speaker, double audible) {
        return speaker == null ? 0.0f : Mth.clamp(speaker.peakLevel(audible, PEAK_HOLD_FRAMES), 0.0f, 1.0f);
    }
}
