package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.block.ScreenBlock;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.speaker.SpeakerFinish;
import com.nachtraben.soundstage.client.video.CaptionPages;
import com.nachtraben.soundstage.client.video.ClientSubtitlePictures;
import com.nachtraben.soundstage.client.video.ClientSubtitles;
import com.nachtraben.soundstage.client.video.ClientVideoReceivers;
import com.nachtraben.soundstage.client.video.NowPlayingCards;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import com.nachtraben.soundstage.core.video.DisplayLayout;
import com.nachtraben.soundstage.core.video.DisplayWait;
import com.nachtraben.soundstage.core.video.SoundbarDock;
import com.nachtraben.soundstage.core.video.PictureEdge;
import com.nachtraben.soundstage.core.video.PictureWire;
import com.nachtraben.soundstage.core.video.SubtitleCue;
import com.nachtraben.soundstage.core.video.SubtitlePlacement;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
//? if <1.21.11 {
import net.minecraft.client.renderer.MultiBufferSource;
//?}
import net.minecraft.client.renderer.RenderType;
import dev.armadeus.armalib.render.ArmaBlockEntityRenderer;
import dev.armadeus.armalib.render.Cameras;
import dev.armadeus.armalib.render.DrawTarget;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

public class ScreenBlockEntityRenderer extends ArmaBlockEntityRenderer<ScreenBlockEntity> {

    private static final Set<BlockPos> CAPTION_ANNOUNCED =
            ConcurrentHashMap.newKeySet();

    // Each world logs its own displays' first captions.
    public static void forgetAnnounced() {
        CAPTION_ANNOUNCED.clear();
    }

    private static final float DEPTH_UNITS = 1f;
    // The picture's plane, from the block's centre along its facing.
    static final double PICTURE_FACE = DEPTH_UNITS / 16.0 - 0.5;

    private static final float BEZEL_UNITS = 1f;


    private static final float BEZEL_DEPTH_EPSILON = 0.004f;

    private static final RenderType BEZEL_TYPE = SoundstageRenderTypes.entitySolid(TextureAtlas.LOCATION_BLOCKS);

    private static final int CASING_RGB = 0x1E1E1E;

    private static final int HELD_TINT = 0x4C4C4C;
    private static final float BARS_WIDTH = 1f / 3f;
    private static final float BARS_MAX_HEIGHT = 0.6f;
    private static final float BAR_SPAN = 84f;
    private static final float BAR_WIDTH = 12f;
    private static final float BAR_STEP = 18f;
    private static final float BAR_HEIGHT = 50f;
    private static final ResourceLocation BARS_PALETTE =
            ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "textures/misc/loading_bars.png");

    private static final int DRAW_DISTANCE = 512;

    public ScreenBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public int getViewDistance() {
        return DRAW_DISTANCE;
    }

    //? if neoforge {
    @Override
    public AABB getRenderBoundingBox(ScreenBlockEntity blockEntity) {
        return blockEntity.displayBox();
    }
    //?}

    @FunctionalInterface
    private interface CaptionTexture {
        void caption(PoseStack poseStack, Matrix4f matrix, Overprint quad, int argb);
    }

    @Override
    public void render(ScreenBlockEntity blockEntity, float partialTick, PoseStack poseStack, DrawTarget target,
                       int light, int overlay) {
        // The game draws a removed block entity until its section rebuilds; the block is gone, so draw nothing.
        if (blockEntity.isRemoved()) return;
        draw(blockEntity, poseStack, GeometrySinks.of(poseStack, target), captionTextures(target),
                light);
    }

    //? if >=1.21.11 {
    /*private static CaptionTexture captionTextures(DrawTarget target) {
        net.minecraft.client.renderer.OrderedSubmitNodeCollector late = target.collector().order(1);
        return (stack, matrix, quad, argb) -> late.submitCustomGeometry(stack,
                SoundstageRenderTypes.caption(quad.texture()),
                (pose, consumer) -> Overprint.draw(pose.pose(), consumer, quad, argb));
    }
    *///?} else {
    private static CaptionTexture captionTextures(DrawTarget target) {
        return (stack, matrix, quad, argb) -> {
            if (IrisCompat.isRenderingShadows() || PENDING_TEXTURES.full()) return;
            PENDING_TEXTURES.add(new PendingTexture(
                    new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(matrix),
                    quad, argb));
        };
    }

    private record PendingTexture(Matrix4f modelView, Overprint quad, int argb) {}

    private static final int MAX_PENDING_CAPTIONS = 256;

    private static final FrameQueue<PendingTexture> PENDING_TEXTURES = new FrameQueue<>(MAX_PENDING_CAPTIONS);

    private static MultiBufferSource.BufferSource captionBuffers;

    private static MultiBufferSource.BufferSource captionBuffers() {
        if (captionBuffers == null) {
            //? if <1.21 {
            /*captionBuffers = MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.BufferBuilder(4096));
            *///?} else {
            captionBuffers = MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.ByteBufferBuilder(4096));
            //?}
        }
        return captionBuffers;
    }

    public static void flushCaptions() {
        if (PENDING_TEXTURES.isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        MultiBufferSource.BufferSource shared = minecraft.renderBuffers().bufferSource();
        if (shared.getClass() != MultiBufferSource.BufferSource.class) {
            shared.endBatch();
        } else {
            shared.endLastBatch();
        }
        MultiBufferSource.BufferSource buffers = captionBuffers();
        //? if <1.21 {
        /*PoseStack modelView = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        *///?} else {
        org.joml.Matrix4fStack modelView = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        //?}
        com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        try {
            for (PendingTexture caption : PENDING_TEXTURES) {
                //? if <1.21 {
                /*var consumer = com.mojang.blaze3d.vertex.VertexConsumer.of(
                        buffers.getBuffer(SoundstageRenderTypes.caption(caption.quad().texture())));
                Overprint.draw(caption.modelView(), consumer, caption.quad(), caption.argb());
                consumer.finish();
                *///?} else {
                Overprint.draw(caption.modelView(), buffers.getBuffer(SoundstageRenderTypes.caption(
                        caption.quad().texture())), caption.quad(), caption.argb());
                //?}
            }
            buffers.endBatch();
        } finally {
            PENDING_TEXTURES.clear();
            //? if <1.21 {
            /*modelView.popPose();
            *///?} else {
            modelView.popMatrix();
            //?}
            com.mojang.blaze3d.systems.RenderSystem.applyModelViewMatrix();
        }
    }
    //?}

    private static final double FOV_MODIFIER_MAX = 1.5;
    private static final double[] ORIGIN = new double[3];

    // Judged for the whole display at the widest FOV the game allows, so a display partly on screen still decodes.
    private static boolean displayInView(BlockPos pos, Direction facing, DisplayLayout layout) {
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = Cameras.main();
        if (camera == null) return true;
        Vec3 eye = Cameras.position(camera);
        Vector3fc forward = Cameras.forward(camera);
        Vector3fc up = Cameras.up(camera);
        Vector3fc left = Cameras.left(camera);
        Direction right = facing.getCounterClockWise();
        ScreenSights.plane(pos, facing, layout, ORIGIN);
        double originX = ORIGIN[0];
        double originY = ORIGIN[1];
        double originZ = ORIGIN[2];
        double aspect = Math.max(1, minecraft.getWindow().getWidth())
                / (double) Math.max(1, minecraft.getWindow().getHeight());
        double tanVertical = Math.tan(Math.min(Math.toRadians(minecraft.options.fov().get()) * FOV_MODIFIER_MAX / 2,
                Math.toRadians(89)));
        double tanHorizontal = tanVertical * aspect;
        int outsideAll = 0b11111;
        for (int corner = 0; corner < 4; corner++) {
            int across = (corner & 1) * layout.widthCells();
            int upward = (corner >> 1) * layout.heightCells();
            double dx = originX + right.getStepX() * across - eye.x;
            double dy = originY + upward - eye.y;
            double dz = originZ + right.getStepZ() * across - eye.z;
            double depth = dx * forward.x() + dy * forward.y() + dz * forward.z();
            double sideways = dx * left.x() + dy * left.y() + dz * left.z();
            double height = dx * up.x() + dy * up.y() + dz * up.z();
            int outside = 0;
            if (depth < 0) outside |= 1;
            if (sideways > depth * tanHorizontal) outside |= 2;
            if (-sideways > depth * tanHorizontal) outside |= 4;
            if (height > depth * tanVertical) outside |= 8;
            if (-height > depth * tanVertical) outside |= 16;
            outsideAll &= outside;
        }
        return outsideAll == 0;
    }

    private record DisplayAnswers(boolean inView, @Nullable ClientVideoReceivers.Frame frame, boolean card,
                                  boolean waiting, ScreenBlockEntity.FitMode fitMode,
                                  boolean hasSoundbar, SpeakerFinish soundbarFinish, boolean soundbarGrille,
                                  @Nullable BlockPos dockPos) {}

    // Every block of a display asks the same of it each frame; the first block to ask answers for the others.
    private static final Map<BlockPos, DisplayAnswers> ANSWERS = new HashMap<>();
    private static long answersFrame = -1;

    private static void drawDockedSoundbar(ScreenBlockEntity blockEntity, DisplayLayout layout, int col, int row,
                                           Direction facing, int rx, int rz, @Nullable BlockPos receiverPos,
                                           DisplayAnswers answers, PoseStack poseStack, GeometrySink sink,
                                           int packedLight) {
        float barBlocks = layout.widthCells() == 1 ? 1.0f
                : (float) Math.min(4.0, Math.max(1.6, layout.widthCells() * 0.78));
        float dxRight = layout.widthCells() * 0.5f - (col + 0.5f);
        float rotY = switch (facing) {
            case WEST -> 90f;
            case SOUTH -> 180f;
            case EAST -> 270f;
            default -> 0f;
        };
        poseStack.pushPose();
        poseStack.translate(rx * dxRight, -row, rz * dxRight);
        poseStack.mulPose(Axis.YP.rotationDegrees(rotY));
        poseStack.translate(-(barBlocks - 1.0f) * 0.5f, 0.0, 0.0);
        SpeakerBlockEntityRenderer.renderDockedSoundbar(barBlocks * 16.0f,
                answers.soundbarFinish(), answers.soundbarGrille(), receiverPos, answers.dockPos(),
                blockEntity.getBlockPos(), poseStack, sink, packedLight, OverlayTexture.NO_OVERLAY);
        poseStack.popPose();
    }

    private static DisplayAnswers answers(ScreenBlockEntity blockEntity, @Nullable BlockPos receiverPos,
                                          Direction facing, DisplayLayout layout) {
        long renderFrame = ClientAudioReceiver.renderFrame();
        if (renderFrame != answersFrame) {
            ANSWERS.clear();
            answersFrame = renderFrame;
        }
        BlockPos anchorPos = ScreenBlockEntity.anchorPosition(blockEntity.getBlockPos(), facing, layout);
        DisplayAnswers known = ANSWERS.get(anchorPos);
        if (known != null) return known;

        ScreenBlockEntity.FitMode fitMode = ScreenBlockEntity.FitMode.FIT;
        boolean hasSoundbar = false;
        SpeakerFinish soundbarFinish = SpeakerFinish.DEFAULT;
        boolean soundbarGrille = false;
        BlockPos dockPos = null;
        if (blockEntity.getLevel() != null
                && blockEntity.getLevel().getBlockEntity(anchorPos) instanceof ScreenBlockEntity anchor) {
            fitMode = anchor.getFitMode();
            ScreenBlockEntity dock = anchor.dockHolder();
            if (dock != null) {
                hasSoundbar = true;
                soundbarFinish = dock.getSoundbarFinish();
                soundbarGrille = dock.isSoundbarGrille();
                dockPos = dock.getBlockPos();
            }
        }

        boolean inView = receiverPos != null && displayInView(blockEntity.getBlockPos(), facing, layout);
        // A receiver sending no picture shows its card, so its displays need no judging.
        boolean viewed = receiverPos != null && !ClientVideoReceivers.noPictureComing(receiverPos)
                && ScreenSights.viewed(anchorPos, blockEntity.getBlockPos(), facing, layout, inView,
                fitMode == ScreenBlockEntity.FitMode.FILL, hasSoundbar ? SoundbarDock.BAND_UNITS / 16.0 : 0);
        ClientVideoReceivers.Frame frame = receiverPos == null ? null
                : ClientVideoReceivers.present(receiverPos, viewed, layout.widthCells(), layout.heightCells());
        boolean card = false;
        boolean waiting = false;
        if (receiverPos != null) {
            switch (ClientVideoReceivers.shown(receiverPos, frame != null, viewed)) {
                case LOADING -> {
                    waiting = true;
                    if (frame == null) frame = ClientVideoReceivers.held(receiverPos);
                }
                case CARD -> {
                    frame = NowPlayingCards.frame(receiverPos, anchorPos, layout.widthCells(), layout.heightCells());
                    card = frame != null;
                }
                case PICTURE -> ScreenSights.picture(anchorPos, frame.width(), frame.height());
            }
        }
        DisplayAnswers answers = new DisplayAnswers(inView, frame, card, waiting, fitMode,
                hasSoundbar, soundbarFinish, soundbarGrille, dockPos);
        ANSWERS.put(anchorPos, answers);
        return answers;
    }

    private void draw(ScreenBlockEntity blockEntity, PoseStack poseStack, GeometrySink sink, CaptionTexture textured,
            int packedLight) {
        BlockState state = blockEntity.getBlockState();
        if (!(state.getBlock() instanceof ScreenBlock)) return;
        Direction facing = state.getValue(ScreenBlock.FACING);

        DisplayLayout layout = blockEntity.getDisplayLayout();
        if (layout == null) return;
        int col = layout.startCol();
        int row = layout.startRow();

        BlockPos receiverPos = blockEntity.getReceiverPos();
        DisplayAnswers answers = answers(blockEntity, receiverPos, facing, layout);
        boolean inView = answers.inView();
        ClientVideoReceivers.Frame frame = answers.frame();
        boolean card = answers.card();
        boolean waiting = answers.waiting();
        ScreenBlockEntity.FitMode fitMode = answers.fitMode();
        boolean hasSoundbar = answers.hasSoundbar();
        float soundbarBand = hasSoundbar ? SoundbarDock.BAND_UNITS / 16f : 0f;

        DisplayLayout.Slice slice = null;
        DisplayLayout.Rect picture = null;
        if (frame != null) {
            picture = DisplayLayout.pictureArea(frame.width(), frame.height(), layout.widthCells(),
                    layout.heightCells(), fitMode == ScreenBlockEntity.FitMode.FILL && !card, soundbarBand);
            slice = DisplayLayout.slice(picture, col, row);
        }

        boolean bezelLeft = !layout.contains(col - 1, row);
        boolean bezelRight = !layout.contains(col + 1, row);
        boolean bezelBottom = !layout.contains(col, row - 1);
        boolean bezelTop = !layout.contains(col, row + 1);

        Direction right = facing.getCounterClockWise();
        int rx = right.getStepX(), rz = right.getStepZ();
        int fx = facing.getStepX(), fz = facing.getStepZ();

        float depth = DEPTH_UNITS / 16f;
        float bezelDepth = depth + BEZEL_DEPTH_EPSILON;
        float bezelWidth = BEZEL_UNITS / 16f;
        float bottomBezelHeight = hasSoundbar ? soundbarBand + bezelWidth * 0.45f : bezelWidth;
        boolean smooth = SoundstageRenderTypes.videoEdgesReady();
        boolean ownProgram = smooth && !IrisCompat.isShaderPackInUse();

        poseStack.pushPose();
        poseStack.translate(0.5D, 0.5D, 0.5D);
        DisplayLayout.Slice finalSlice = slice;
        sink.emit(BEZEL_TYPE, AtlasSprites.white((pose, consumer) -> {
            if (finalSlice == null) {
                blackQuad(pose, consumer, rx, rz, fx, fz, 0f, 1f, 0f, 1f, depth, RenderLight.FULL_BRIGHT);
            } else {
                float left = (float) finalSlice.cellX();
                float edge = left + (float) finalSlice.cellWidth();
                float bottom = (float) finalSlice.cellY();
                float top = bottom + (float) finalSlice.cellHeight();
                if (left > 0f) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, 0f, left, 0f, 1f, depth, RenderLight.FULL_BRIGHT);
                }
                if (edge < 1f) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, edge, 1f, 0f, 1f, depth, RenderLight.FULL_BRIGHT);
                }
                if (bottom > 0f) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, left, edge, 0f, bottom, depth, RenderLight.FULL_BRIGHT);
                }
                if (top < 1f) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, left, edge, top, 1f, depth, RenderLight.FULL_BRIGHT);
                }
            }

            if (bezelLeft || bezelRight || bezelBottom || bezelTop) {
                float interiorLeft = bezelLeft ? bezelWidth : 0f;
                float interiorRight = 1f - (bezelRight ? bezelWidth : 0f);
                float interiorBottom = bezelBottom ? bottomBezelHeight : 0f;
                float interiorTop = 1f - (bezelTop ? bezelWidth : 0f);
                if (bezelLeft) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, 0f, interiorLeft, 0f, 1f, bezelDepth, packedLight);
                }
                if (bezelRight) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, interiorRight, 1f, 0f, 1f, bezelDepth, packedLight);
                }
                if (bezelBottom) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, interiorLeft, interiorRight, 0f, interiorBottom,
                            bezelDepth, packedLight);
                }
                if (bezelTop) {
                    blackQuad(pose, consumer, rx, rz, fx, fz, interiorLeft, interiorRight, interiorTop, 1f,
                            bezelDepth, packedLight);
                }
            }

            casing(pose, consumer, rx, rz, fx, fz, bezelLeft, bezelRight, bezelBottom, bezelTop,
                    bezelDepth, packedLight);
        }));

        if (finalSlice != null) {
            int tint = waiting ? HELD_TINT : 0xFFFFFF;
            DisplayLayout.Rect seen = DisplayLayout.visible(picture, layout.widthCells(), layout.heightCells(),
                    bezelWidth, bottomBezelHeight);
            DisplayLayout.Rect edges = smooth ? new DisplayLayout.Rect(seen.x() - col, seen.y() - row, seen.width(),
                    seen.height()) : null;
            DisplayLayout.Slice reach = finalSlice.widened(EDGE_REACH);
            DisplayLayout.Slice level = ownProgram ? reach : finalSlice;
            float levelDepth = ownProgram ? bezelDepth : depth;
            sink.emit(SoundstageRenderTypes.video(frame.texture(), ownProgram),
                    (pose, consumer) -> quad(pose, consumer, rx, rz, fx, fz, levelDepth, level, tint,
                            ownProgram ? edges : null));
            if (ScreenOverlay.active() && !waiting) {
                recordOverlay(poseStack.last(), frame.texture(), rx, rz, fx, fz, edges != null ? bezelDepth : depth,
                        edges != null ? reach : finalSlice, edges);
            }
        }

        if (hasSoundbar && col == layout.anchorCol() && row == layout.anchorRow()) {
            drawDockedSoundbar(blockEntity, layout, col, row, facing, rx, rz, receiverPos, answers, poseStack, sink,
                    packedLight);
        }

        if (picture != null && !waiting && !card && SoundstageAppearance.get().showSubtitles()) {
            ClientSubtitlePictures.Shown subtitle = ClientSubtitlePictures.shown(receiverPos, frame.ptsMillis(),
                    inView);
            if (subtitle != null) {
                drawPicture(poseStack, textured, facing, subtitle, picture, col, row, depth,
                        bezelLeft ? bezelWidth : 0f, bezelRight ? bezelWidth : 0f,
                        bezelBottom ? bottomBezelHeight : 0f, bezelTop ? bezelWidth : 0f);
            }
        }

        if (waiting) {
            float centreX = layout.widthCells() / 2f;
            float centreY = layout.heightCells() / 2f;
            int barsCol = Math.min(layout.widthCells() - 1, (int) Math.floor(centreX));
            int barsRow = Math.min(layout.heightCells() - 1, (int) Math.floor(centreY));
            if (col == barsCol && row == barsRow) {
                float[] rects = loadingBars(centreX - col, centreY - row, layout.widthCells(),
                        layout.heightCells(), System.nanoTime());
                float barsDepth = depth + CAPTION_DEPTH_EPSILON;
                // Hard edges here: the opaque level copy can't blend a soft edge over a held picture, it darkens it.
                sink.emit(SoundstageRenderTypes.video(BARS_PALETTE, ownProgram), (pose, consumer) -> {
                    for (int r = 0; r < rects.length; r += 4) {
                        quad(pose, consumer, rx, rz, fx, fz, barsDepth, rects[r], rects[r + 1], rects[r + 2],
                                rects[r + 3], 0.5f, 0.5f, 0.5f, 0.5f, 0xFFFFFF, null);
                    }
                });
                if (ScreenOverlay.active()) {
                    float redrawReach = smooth ? EDGE_REACH : 0f;
                    for (int r = 0; r < rects.length; r += 4) {
                        recordOverlay(poseStack.last(), BARS_PALETTE, rx, rz, fx, fz, barsDepth,
                                rects[r] - redrawReach, rects[r + 1] - redrawReach, rects[r + 2] + redrawReach,
                                rects[r + 3] + redrawReach, 0.5f, 0.5f, 0.5f, 0.5f,
                                smooth ? barEdges(rects, r) : null);
                    }
                }
            }
        }

        if (frame != null && !waiting && col == layout.anchorCol() && row == layout.anchorRow()
                && SoundstageAppearance.get().showSubtitles()) {
            String sample = CaptionPages.sample(blockEntity.getBlockPos());
            SubtitleCue cue = sample != null || card ? null : ClientSubtitles.active(receiverPos, frame.ptsMillis());
            String caption = sample != null ? sample : cue == null ? null : cue.visibleText(frame.ptsMillis());
            if (caption != null && !caption.isEmpty()) {
                CaptionStyle style = SoundstageAppearance.get().captionStyle();
                float fade = cue == null || !style.fade() ? 1f : fade(cue, frame.ptsMillis());
                DisplayLayout.Rect visible =
                        DisplayLayout.visible(picture, layout.widthCells(), layout.heightCells(), 0);
                DisplayLayout.Rect area = layout.captionArea(visible);
                if (area != null && fade > 0) {
                    String key = blockEntity.captionPage(sample != null, receiverPos, layout.widthCells(),
                            layout.heightCells());
                    renderCaption(poseStack, textured, facing, visible, area, layout.heightCells(), col, row, depth,
                            caption, key, style, fade);
                }
                if (sample == null && CAPTION_ANNOUNCED.add(receiverPos)) {
                    LoggerFactory.getLogger("Soundstage").info(area != null
                            ? "drawing subtitles for receiver {} on its display." :
                            "a subtitle is due for receiver {}, but its display has no row to draw it on.",
                            receiverPos.toShortString());
                }
            }
        }

        poseStack.popPose();
    }

    private static final float CAPTION_DEPTH_EPSILON = BEZEL_DEPTH_EPSILON * 3f;
    private static final float EDGE_REACH = 1f / 8f;

    static final long FADE_MILLIS = 200;

    private static float fade(SubtitleCue cue, long ptsMillis) {
        float in = (ptsMillis - cue.startMs()) / (float) FADE_MILLIS;
        float out = (cue.endMs() - ptsMillis) / (float) FADE_MILLIS;
        return Math.max(0f, Math.min(1f, Math.min(in, out)));
    }

    private static void renderCaption(PoseStack poseStack, CaptionTexture textured, Direction facing,
                                      DisplayLayout.Rect picture, DisplayLayout.Rect area, int displayHeight, int col,
                                      int row, float depth, String text, String key, CaptionStyle style, float fade) {
        float lineHeightBlocks = (float) Math.max(0.06, picture.height() / style.linesPerPicture());
        float scale = lineHeightBlocks / Minecraft.getInstance().font.lineHeight;
        int maxUnits = Math.max(20, (int) (0.9 * area.width() / scale));
        CaptionPages.Shown shown = CaptionPages.request(key, text, maxUnits, scale, style);
        if (shown == null || shown.lines() == 0) return;
        float lineCount = shown.lines();

        float stackHeight = lineCount * CAPTION_LINE_ADVANCE * scale;
        double margin = picture.height() * CAPTION_BOTTOM_MARGIN;
        double stackBottom = switch (style.position()) {
            case FOOT -> area.y() + margin;
            case INSIDE -> Math.max(area.y(), picture.y()) + margin;
            case TOP -> displayHeight - margin - stackHeight;
        };

        poseStack.pushPose();
        float yaw = -facing.toYRot();
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        float xCenter = (float) (area.x() + area.width() / 2.0 - (col + 0.5));
        float yBase = (float) (stackBottom - (row + 0.5)) + CAPTION_BOX_BOTTOM * scale;
        float z = depth - 0.5f + CAPTION_DEPTH_EPSILON;
        poseStack.translate(xCenter, yBase, z);
        poseStack.scale(scale, -scale, scale);

        int argb = Math.round(fade * 255) << 24 | 0xFFFFFF;
        Matrix4f matrix = poseStack.last().pose();
        overprint(poseStack, textured, matrix, captionQuad(shown), argb);
        poseStack.popPose();
    }

    // The painted part of the caption's texture as one quad in the game font's units, its foot below the lowest box.
    static Overprint captionQuad(CaptionPages.Shown shown) {
        float u0 = shown.u0(), u1 = 1f - u0, v0 = shown.v0();
        float x1 = (0.5f - u0) * shown.widthUnits(), x0 = -x1;
        float bottom = CAPTION_BOX_BOTTOM + shown.footUnits(), top = bottom - (1f - v0) * shown.heightUnits();
        return new Overprint(shown.texture(), x0, bottom, x1, top, u0, 1f, u1, v0);
    }

    // Under a shader pack the overlay draws it after the pack's last pass; otherwise it goes the caption's own way.
    private static void overprint(PoseStack poseStack, CaptionTexture textured, Matrix4f matrix, Overprint quad,
                                  int argb) {
        if (!ScreenOverlay.ownsCaptions()) textured.caption(poseStack, matrix, quad, argb);
        if (ScreenOverlay.active()) ScreenOverlay.recordCaption(new Matrix4f(matrix), quad, argb);
    }

    private static final float[] PICTURE_PART = new float[8];

    // Each screen block draws its own share of each part, so a missing block shows nothing and a bezel covers its edge.
    private static void drawPicture(PoseStack poseStack, CaptionTexture textured, Direction facing,
                                    ClientSubtitlePictures.Shown shown, DisplayLayout.Rect picture, int col, int row,
                                    float depth, float insetLeft, float insetRight, float insetBottom,
                                    float insetTop) {
        PictureWire wire = shown.wire();
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        poseStack.translate(-0.5f, -0.5f, depth - 0.5f + CAPTION_DEPTH_EPSILON);
        Matrix4f matrix = poseStack.last().pose();
        int atlasRow = 0;
        for (int part = 0; part < wire.parts(); part++) {
            float[] at = PICTURE_PART;
            if (SubtitlePlacement.onBlock(picture, wire, part, atlasRow, col, row, insetLeft, insetRight, insetBottom,
                    insetTop, at)) {
                overprint(poseStack, textured, matrix,
                        new Overprint(shown.texture(), at[0], at[1], at[2], at[3], at[4], at[7], at[6], at[5]),
                        0xFFFFFFFF);
            }
            atlasRow += wire.height(part);
        }
        poseStack.popPose();
    }

    private static final float CAPTION_BOX_TOP = -0.5f;
    private static final float CAPTION_BOX_BOTTOM = 11.5f;
    private static final float CAPTION_LINE_ADVANCE = CAPTION_BOX_BOTTOM - CAPTION_BOX_TOP;

    private static final double CAPTION_BOTTOM_MARGIN = 0.07;

    // A quad's four corners, x, y and z each, read as soon as they are written; only the render thread draws.
    private static final float[] CORNERS = new float[12];
    // A normal or a position, read at once.
    private static final Vector3f SCRATCH = new Vector3f();

    private static void corner(float[] corners, int at, int rx, int rz, int fx, int fz, float u, float v,
                               float depth) {
        corners[at * 3] = rx * (u - 0.5f) + fx * (depth - 0.5f);
        corners[at * 3 + 1] = v - 0.5f;
        corners[at * 3 + 2] = rz * (u - 0.5f) + fz * (depth - 0.5f);
    }

    // A rectangle on the face: its bottom left, bottom right, top right and top left corners.
    private static float[] faceCorners(int rx, int rz, int fx, int fz, float left, float bottom, float right,
                                       float top, float depth) {
        float[] corners = CORNERS;
        corner(corners, 0, rx, rz, fx, fz, left, bottom, depth);
        corner(corners, 1, rx, rz, fx, fz, right, bottom, depth);
        corner(corners, 2, rx, rz, fx, fz, right, top, depth);
        corner(corners, 3, rx, rz, fx, fz, left, top, depth);
        return corners;
    }

    private static void emitCorners(PoseStack.Pose pose, VertexConsumer consumer, float[] c, int rgb,
                                    int nx, int ny, int nz, int light) {
        Mesh.emitQuad(pose, consumer, c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], c[11],
                rgb, 255, nx, ny, nz, light, OverlayTexture.NO_OVERLAY);
    }

    private static void blackQuad(PoseStack.Pose pose, VertexConsumer consumer,
                                  int rx, int rz, int fx, int fz,
                                  float left, float right, float bottom, float top,
                                  float depth, int light) {
        emitCorners(pose, consumer, faceCorners(rx, rz, fx, fz, left, bottom, right, top, depth), 0x000000,
                fx, 0, fz, light);
    }

    static float[] loadingBars(float centreU, float centreV, int widthCells, int heightCells, long nanos) {
        float width = Math.min(widthCells * BARS_WIDTH, heightCells * BARS_MAX_HEIGHT * BAR_SPAN / BAR_HEIGHT);
        float unit = width / BAR_SPAN;
        float left = centreU - width / 2f;
        float base = centreV - BAR_HEIGHT * unit / 2f;
        float[] rects = new float[DisplayWait.BARS * 4];
        int n = 0;
        for (int bar = 0; bar < DisplayWait.BARS; bar++) {
            float x0 = left + bar * BAR_STEP * unit;
            float x1 = x0 + BAR_WIDTH * unit;
            float top = base + BAR_HEIGHT * unit * DisplayWait.barScale(nanos, bar);
            rects[n++] = x0;
            rects[n++] = base;
            rects[n++] = x1;
            rects[n++] = top;
        }
        return rects;
    }

    private static DisplayLayout.Rect barEdges(float[] rects, int r) {
        return new DisplayLayout.Rect(rects[r], rects[r + 1], rects[r + 2] - rects[r], rects[r + 3] - rects[r + 1]);
    }

    private static void casing(PoseStack.Pose pose, VertexConsumer consumer, int rx, int rz, int fx, int fz,
                               boolean left, boolean right, boolean bottom, boolean top, float front, int light) {
        casingQuad(pose, consumer, rx, rz, fx, fz,
                0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 0f, 0f, -fx, 0, -fz, light);
        if (left) {
            casingQuad(pose, consumer, rx, rz, fx, fz,
                    0f, 0f, 0f, 0f, 0f, front, 0f, 1f, front, 0f, 1f, 0f, -rx, 0, -rz, light);
        }
        if (right) {
            casingQuad(pose, consumer, rx, rz, fx, fz,
                    1f, 0f, 0f, 1f, 1f, 0f, 1f, 1f, front, 1f, 0f, front, rx, 0, rz, light);
        }
        if (bottom) {
            casingQuad(pose, consumer, rx, rz, fx, fz,
                    0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, front, 0f, 0f, front, 0, -1, 0, light);
        }
        if (top) {
            casingQuad(pose, consumer, rx, rz, fx, fz,
                    0f, 1f, 0f, 0f, 1f, front, 1f, 1f, front, 1f, 1f, 0f, 0, 1, 0, light);
        }
    }

    private static void casingQuad(PoseStack.Pose pose, VertexConsumer consumer, int rx, int rz, int fx, int fz,
                                   float u0, float v0, float d0, float u1, float v1, float d1,
                                   float u2, float v2, float d2, float u3, float v3, float d3,
                                   int nx, int ny, int nz, int light) {
        float[] corners = CORNERS;
        corner(corners, 0, rx, rz, fx, fz, u0, v0, d0);
        corner(corners, 1, rx, rz, fx, fz, u1, v1, d1);
        corner(corners, 2, rx, rz, fx, fz, u2, v2, d2);
        corner(corners, 3, rx, rz, fx, fz, u3, v3, d3);
        emitCorners(pose, consumer, corners, CASING_RGB, nx, ny, nz, light);
    }

    private static void recordOverlay(PoseStack.Pose pose, ResourceLocation texture, int rx, int rz, int fx, int fz,
                                      float depth, float left, float bottom, float right, float top,
                                      float u0, float v0, float u1, float v1, @Nullable DisplayLayout.Rect edges) {
        float[] corners = faceCorners(rx, rz, fx, fz, left, bottom, right, top, depth);
        float[] xyz = new float[12];
        Vector3f p = SCRATCH;
        for (int i = 0; i < 12; i += 3) {
            pose.pose().transformPosition(corners[i], corners[i + 1], corners[i + 2], p);
            xyz[i] = p.x();
            xyz[i + 1] = p.y();
            xyz[i + 2] = p.z();
        }
        int[] light = {
                edge(edges, left, bottom, PictureEdge.NONE), edge(edges, right, bottom, PictureEdge.NONE),
                edge(edges, right, top, PictureEdge.NONE), edge(edges, left, top, PictureEdge.NONE)};
        ScreenOverlay.record(texture, xyz, new float[]{u0, v1, u1, v1, u1, v0, u0, v0}, light);
    }

    private static void recordOverlay(PoseStack.Pose pose, ResourceLocation texture, int rx, int rz, int fx, int fz,
                                      float depth, DisplayLayout.Slice slice, @Nullable DisplayLayout.Rect edges) {
        recordOverlay(pose, texture, rx, rz, fx, fz, depth, (float) slice.cellX(), (float) slice.cellY(),
                (float) (slice.cellX() + slice.cellWidth()), (float) (slice.cellY() + slice.cellHeight()),
                (float) slice.u0(), (float) slice.v0(), (float) slice.u1(), (float) slice.v1(), edges);
    }

    // A quad on the screen's face; with an edge frame its corners carry where they lie across it, for the fade.
    private static void quad(PoseStack.Pose pose, VertexConsumer consumer, int rx, int rz, int fx, int fz, float depth,
                             float left, float bottom, float right, float top, float u0, float v0, float u1, float v1,
                             int tint, @Nullable DisplayLayout.Rect edges) {
        float[] c = faceCorners(rx, rz, fx, fz, left, bottom, right, top, depth);
        Vector3f n = pose.transformNormal(fx, 0, fz, SCRATCH);
        float nx = n.x(), ny = n.y(), nz = n.z();
        int full = RenderLight.FULL_BRIGHT;
        int overlay = OverlayTexture.NO_OVERLAY;
        Mesh.addTintedVertex(consumer, pose, c[0], c[1], c[2], u0, v1, tint, 255, nx, ny, nz,
                edge(edges, left, bottom, full), overlay);
        Mesh.addTintedVertex(consumer, pose, c[3], c[4], c[5], u1, v1, tint, 255, nx, ny, nz,
                edge(edges, right, bottom, full), overlay);
        Mesh.addTintedVertex(consumer, pose, c[6], c[7], c[8], u1, v0, tint, 255, nx, ny, nz,
                edge(edges, right, top, full), overlay);
        Mesh.addTintedVertex(consumer, pose, c[9], c[10], c[11], u0, v0, tint, 255, nx, ny, nz,
                edge(edges, left, top, full), overlay);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer consumer, int rx, int rz, int fx, int fz, float depth,
                             DisplayLayout.Slice slice, int tint, @Nullable DisplayLayout.Rect edges) {
        quad(pose, consumer, rx, rz, fx, fz, depth, (float) slice.cellX(), (float) slice.cellY(),
                (float) (slice.cellX() + slice.cellWidth()), (float) (slice.cellY() + slice.cellHeight()),
                (float) slice.u0(), (float) slice.v0(), (float) slice.u1(), (float) slice.v1(), tint, edges);
    }

    private static int edge(@Nullable DisplayLayout.Rect edges, float x, float y, int otherwise) {
        return edges == null ? otherwise : PictureEdge.packed(x, y, edges);
    }
}
