package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.logging.LogUtils;
import com.nachtraben.soundstage.core.BakeRetention;
import com.nachtraben.soundstage.core.BlendLayer;
import com.nachtraben.soundstage.core.DrawOrder;
import com.nachtraben.soundstage.core.FlushRule;
import com.nachtraben.soundstage.core.PackedLight;
import com.nachtraben.soundstage.core.WooferKinematics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
//? if >=1.21 {
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
//?}
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.armadeus.armalib.render.RetainedMesh;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.nachtraben.soundstage.core.TurnPool;
import java.util.function.IntConsumer;

public final class StaticMesh {

    static final Logger LOGGER = LogUtils.getLogger();

    // A nested holder, so loading this class names no client-only type until a draw reads OverlayTexture.
    private static final class NoOverlay {
        static final int U =
                OverlayTexture.NO_OVERLAY & 0xFFFF;
        static final int V =
                OverlayTexture.NO_OVERLAY >> 16;

        private NoOverlay() {}
    }

    private static final Matrix4f DRAW_MATRIX = new Matrix4f();
    private static final Vector3f DISPLACEMENT = new Vector3f();
    private static final Vector3f REPLAY_NORMAL = new Vector3f();

    // Where a bake's buffer starts; it grows as a large bake needs, so a small one does not take megabytes.
    private static final int BAKE_BUFFER_BYTES = 256 << 10;

    private static final class BakeBuilder implements AutoCloseable {
        //? if >=1.21 {
        private final ByteBufferBuilder allocation = new ByteBufferBuilder(BAKE_BUFFER_BYTES);
        private final BufferBuilder builder;

        BakeBuilder(RenderType type) {
            builder = new BufferBuilder(allocation, type.mode(), type.format());
        }

        VertexConsumer consumer() {
            return builder;
        }

        MeshData build() {
            return builder.build();
        }

        @Override
        public void close() {
            allocation.close();
        }
        //?} else {
        /*private static final java.util.ArrayDeque<BufferBuilder> POOL = new java.util.ArrayDeque<>();
        private final BufferBuilder builder;
        private final com.mojang.blaze3d.vertex.VertexConsumer.Adapter consumer;

        BakeBuilder(RenderType type) {
            BufferBuilder pooled = POOL.poll();
            builder = pooled != null ? pooled : new BufferBuilder(256 * 1024);
            builder.begin(type.mode(), type.format());
            consumer = com.mojang.blaze3d.vertex.VertexConsumer.of(builder);
        }

        VertexConsumer consumer() {
            return consumer;
        }

        MeshData build() {
            consumer.finish();
            return builder.endOrDiscardIfEmpty();
        }

        @Override
        public void close() {
            if (builder.building()) builder.discard();
            POOL.push(builder);
        }
        *///?}
    }

    private static void free(MeshData mesh) {
        //? if >=1.21 {
        mesh.close();
        //?} else {
        /*mesh.release();
        *///?}
    }

    enum Form { BUFFERS, RECORDED, SPLIT }

    // Bakes every block entity shares: the key holds what a bake draws, and its light is a variant under the key.
    private static final StaticMesh SHARED = new StaticMesh();

    private final MeshCache table = new MeshCache();

    public static StaticMesh shared() {
        return SHARED;
    }

    // A kept vertex is an object of sixteen four-byte fields with its header and its slot in the list.
    private static final int KEPT_VERTEX_BYTES = 84;

    static final class Baked {
        final Map<RenderType, RetainedMesh> buffers = new LinkedHashMap<>();
        final Map<RenderType, RetainedMesh> restDeforming = new LinkedHashMap<>();
        final Set<RenderType> noDeformSource = new HashSet<>();
        final Map<RenderType, List<Vertex>> recorded = new LinkedHashMap<>();
        final Map<RenderType, List<Vertex>> lifted = new LinkedHashMap<>();
        final Map<RenderType, DisplacementPass.Source> deformSources = new LinkedHashMap<>();
        // The retention entry that weighs this bake, once the cache keeps it.
        BakeRetention.Entry weighedBy;

        void close() {
            buffers.values().forEach(buffer -> buffer.close());
            restDeforming.values().forEach(buffer -> buffer.close());
            restDeforming.clear();
            buffers.clear();
            recorded.clear();
            lifted.clear();
            deformSources.values().forEach(DisplacementPass.Source::close);
            deformSources.clear();
        }

        // What the cache weighs a bake by: its buffers on the GPU, a moving part's included, and the vertices it keeps.
        long bytes() {
            long total = 0;
            for (Map.Entry<RenderType, RetainedMesh> entry : buffers.entrySet()) {
                total += (long) entry.getValue().vertexCount() * entry.getKey().format().getVertexSize();
            }
            for (Map.Entry<RenderType, RetainedMesh> entry : restDeforming.entrySet()) {
                total += (long) entry.getValue().vertexCount() * entry.getKey().format().getVertexSize();
            }
            for (DisplacementPass.Source source : deformSources.values()) total += source.bytes();
            for (List<Vertex> vertices : recorded.values()) total += (long) vertices.size() * KEPT_VERTEX_BYTES;
            for (List<Vertex> vertices : lifted.values()) total += (long) vertices.size() * KEPT_VERTEX_BYTES;
            return total;
        }
    }

    public static void invalidateAll() {
        AtlasSprites.forget();
        LEVEL.clear();
        SHADOW.clear();
        MeshCache.closeAll();
        IrisCompat.forgetPrograms();
    }

    // Once a frame, after every queued draw is drawn, so the sweep never closes a bake that a queued draw names.
    public static void endFrame() {
        LEVEL.endFrame();
        SHADOW.endFrame();
        LEVEL_ENTRIES.endFrame();
        SHADOW_ENTRIES.endFrame();
        GLOW_ENTRIES.endFrame();
        endSourceFrames();
        MeshCache.sweep();
    }

    private static int baking;

    private static boolean mustBuildLive() {
        return baking > 0;
    }

    static boolean mustReplay(GeometrySink sink) {
        return IrisCompat.isShaderPackInUse() || !sink.levelQueued() || replaysUnqueued(sink);
    }

    static boolean mayDefer(GeometrySink sink) {
        return sink.levelQueued() && (IrisCompat.isRenderingShadows() ? SHADOW : LEVEL).rule.takesDraws();
    }

    // From 26.1 a cached buffer drawn while the level submits could be cleared, so a level draw the queue no longer
    // takes is replayed into the game's own buffers instead.
    private static boolean replaysUnqueued(GeometrySink sink) {
        //? if >=26.1 {
        /*return sink.levelQueued() && !mayDefer(sink);
        *///?} else {
        return false;
        //?}
    }

    // A moving suspension's slots belong to the frame: 26.3 fills them for the level before the shadow pass flushes.
    private static void endSourceFrames() {
        for (DisplacementPass.Source source : LEVEL.feedback()) source.endFrame();
        for (DisplacementPass.Source source : SHADOW.feedback()) {
            if (!LEVEL.feedback().contains(source)) source.endFrame();
        }
        LEVEL.feedback().clear();
        SHADOW.feedback().clear();
    }

    // Builds a bake from what the call passes, so a call needs no capturing lambda; light is the light the call gave.
    @FunctionalInterface
    public interface Builder<C> {
        void build(PoseStack scratch, GeometrySink sink, C context, int light);
    }

    // Draws a moving part where it is now, from what the call passes; displacement is the call's.
    @FunctionalInterface
    public interface DisplacedBuilder<C> {
        void build(PoseStack scratch, GeometrySink sink, C context, int light, float displacement);
    }

    private <C> Baked cached(Object key, int light, Form form, C context, Builder<C> builder) {
        int whole = PackedLight.whole(light);
        boolean extended = IrisCompat.isShaderPackInUse();
        Baked baked = table.find(key, whole, form, extended);
        return baked != null ? baked : table.keep(key, whole, form, extended, bake(context, builder, light, form));
    }

    static void defer(Baked baked, PoseStack.Pose pose, float r, float g, float b, BlendLayer layer) {
        for (var entry : baked.buffers.entrySet()) {
            Pending queued = pending(entry.getKey(), entry.getValue(), pose, r, g, b);
            queued.layer = layer;
            enqueue(queued);
        }
    }

    // Opaque draws go ahead of every blended one, so a glow queued earlier is not painted over by a later block.
    // In a pack's shadow pass glows and glass cast no shadow, cached or live.
    private static void enqueue(Pending pending) {
        boolean shadow = IrisCompat.isRenderingShadows();
        boolean blended = SoundstageRenderTypes.blended(pending.type());
        if (shadow && blended) {
            release(pending);
            return;
        }
        DrawQueue queue = shadow ? SHADOW : LEVEL;
        DisplacementPass.Source source = pending.deformSource();
        if (source != null && !queue.feedback().contains(source)) queue.feedback().add(source);
        (blended ? queue.blended() : queue.opaque()).add(pending);
    }

    private static void deferTranslated(Baked baked, PoseStack.Pose pose, float displacement) {
        if (baked.buffers.isEmpty()) return;
        for (var entry : baked.buffers.entrySet()) {
            RenderType type = SoundstageRenderTypes.undisplaced(entry.getKey());
            Pending queued = pending(type, entry.getValue(), pose, 1f, 1f, 1f);
            queued.modelView.translate(0f, 0f, displacement);
            enqueue(queued);
        }
    }

    public <C> void render(Object key, int light, PoseStack poseStack, GeometrySink liveSink, C context,
                           Builder<C> builder) {
        if (mustBuildLive()) {
            builder.build(poseStack, liveSink, context, light);
            return;
        }
        if (IrisCompat.isShaderPackInUse() || replaysUnqueued(liveSink)) {
            if (mayDefer(liveSink)) {
                defer(cached(key, light, Form.BUFFERS, context, builder), poseStack.last(), 1f, 1f, 1f,
                        BlendLayer.UNDER);
            } else {
                replay(cached(key, light, Form.RECORDED, context, builder), poseStack.last(), liveSink);
            }
            return;
        }
        drawBuffers(cached(key, light, Form.BUFFERS, context, builder), poseStack.last(), Float.NaN,
                mayDefer(liveSink));
    }

    public <C> void renderBlended(BlendLayer layer, Object key, int light, PoseStack poseStack, GeometrySink liveSink,
                                  C context, Builder<C> builder) {
        renderBlended(layer, key, light, 1f, 1f, 1f, poseStack, liveSink, context, builder);
    }

    // The layer orders the part against other blended parts when queued; a replay keeps the order of the calls.
    public <C> void renderBlended(BlendLayer layer, Object key, int light, float tintR, float tintG, float tintB,
                                  PoseStack poseStack, GeometrySink liveSink, C context, Builder<C> builder) {
        if (mustBuildLive()) {
            builder.build(poseStack, tinted(liveSink, tintR, tintG, tintB), context, light);
            return;
        }
        if (liveSink.dropsBlended()) return;
        if (!mayDefer(liveSink) || packReplaysBlended()) {
            replay(cached(key, light, Form.RECORDED, context, builder), poseStack.last(), liveSink, Float.NaN, tintR,
                    tintG, tintB);
            return;
        }
        defer(cached(key, light, Form.BUFFERS, context, builder), poseStack.last(), tintR, tintG, tintB, layer);
    }

    // Under a pack the level's source draws replayed glows after all live opaque geometry, in the pack's own state, at
    // no extra frame cost; only on 1.21.11 are the queued glows drawn late enough to match it.
    private static boolean packReplaysBlended() {
        //? if >=1.21.11 && <26.1 {
        /*return false;
        *///?} else {
        return IrisCompat.isShaderPackInUse();
        //?}
    }

    // Only a part built live inside another bake goes through this; a replay carries its tint itself.
    private static GeometrySink tinted(GeometrySink sink, float r, float g, float b) {
        if (r == 1f && g == 1f && b == 1f) return sink;
        return new GeometrySink() {
            @Override
            public boolean levelQueued() {
                return sink.levelQueued();
            }

            @Override
            public boolean dropsBlended() {
                return sink.dropsBlended();
            }

            @Override
            public void emit(RenderType type, Emitter body) {
                sink.emit(type, (pose, consumer) -> body.accept(pose, new Tint(consumer, r, g, b)));
            }

            @Override
            public void emitBlockModel(RenderType type, BlockState state, int light, int overlay) {
                sink.emitBlockModel(type, state, light, overlay);
            }
        };
    }

    private static final class Tint extends ForwardingVertexConsumer {
        private final float r;
        private final float g;
        private final float b;

        Tint(VertexConsumer delegate, float r, float g, float b) {
            super(delegate);
            this.r = r;
            this.g = g;
            this.b = b;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return super.setColor(Math.round(red * r), Math.round(green * g), Math.round(blue * b), alpha);
        }
    }

    private static final class Pending {
        private RenderType type;
        private RetainedMesh buffer;
        private final Matrix4f modelView = new Matrix4f();
        private final Matrix3f normal = new Matrix3f();
        private final Vector3f offset = new Vector3f();
        private float r = 1f, g = 1f, b = 1f;
        private DisplacementPass.Source deformSource;
        private float displacement;
        private int slot;
        private int turn;
        private BlendLayer layer = BlendLayer.UNDER;

        RenderType type() {
            return type;
        }

        RetainedMesh buffer() {
            return buffer;
        }

        Matrix4f modelView() {
            return modelView;
        }

        Matrix3f normal() {
            return normal;
        }

        float r() {
            return r;
        }

        float g() {
            return g;
        }

        float b() {
            return b;
        }

        DisplacementPass.Source deformSource() {
            return deformSource;
        }

        float displacement() {
            return displacement;
        }

        int slot() {
            return slot;
        }
    }

    private static final ArrayDeque<Pending> PENDING_POOL = new ArrayDeque<>();

    private static Pending pending(RenderType type, RetainedMesh buffer, PoseStack.Pose pose, float r,
                                   float g, float b) {
        Pending entry = PENDING_POOL.pollLast();
        if (entry == null) entry = new Pending();
        entry.type = type;
        entry.buffer = buffer;
        //? if >=1.21.11 {
        /*entry.modelView.set(RenderSystem.getModelViewStack()).mul(pose.pose());
        *///?} else {
        entry.modelView.set(RenderSystem.getModelViewMatrix()).mul(pose.pose());
        //?}
        entry.normal.set(pose.normal());
        entry.turn = turnOf(entry);
        entry.r = r;
        entry.g = g;
        entry.b = b;
        entry.deformSource = null;
        entry.displacement = 0f;
        entry.slot = 0;
        entry.layer = BlendLayer.UNDER;
        return entry;
    }

    private static void recycle(List<Pending> queue) {
        for (Pending entry : queue) release(entry);
        queue.clear();
    }

    private static void release(Pending entry) {
        entry.type = null;
        entry.buffer = null;
        entry.deformSource = null;
        PENDING_POOL.add(entry);
    }

    private static final List<Pending> DEFERRED = new ArrayList<>();

    private static final List<DisplacementPass.Source> FEEDBACK_SOURCES = new ArrayList<>();

    private static final List<Pending> OPAQUE_DEFERRED = new ArrayList<>();

    // Each queue is drawn at points the game reaches once a frame; core's FlushRule says what becomes of draws left
    // at the frame's end, and when the queue is given up for this world.
    private static final class DrawQueue {
        private final List<Pending> opaque;
        private final List<Pending> blended;
        private final List<DisplacementPass.Source> feedback;
        private final FlushRule rule;
        private final String skipped;
        private final String givenUp;
        private boolean skipLogged;

        DrawQueue(List<Pending> opaque, List<Pending> blended, List<DisplacementPass.Source> feedback,
                  boolean carryLate, String skipped, String givenUp) {
            this.opaque = opaque;
            this.blended = blended;
            this.feedback = feedback;
            this.rule = new FlushRule(carryLate);
            this.skipped = skipped;
            this.givenUp = givenUp;
        }

        List<Pending> opaque() {
            return opaque;
        }

        List<Pending> blended() {
            return blended;
        }

        List<DisplacementPass.Source> feedback() {
            return feedback;
        }

        boolean isEmpty() {
            return opaque.isEmpty() && blended.isEmpty();
        }

        void clear() {
            recycle(opaque);
            recycle(blended);
            feedback.clear();
            rule.reset();
        }

        void endFrame() {
            switch (rule.endFrame(!isEmpty())) {
                case CARRY -> {
                    keepRigid(opaque);
                    keepRigid(blended);
                }
                case SKIP -> {
                    dropDraws();
                    if (!skipLogged) {
                        skipLogged = true;
                        LOGGER.info(skipped);
                    }
                }
                case MISSED -> dropDraws();
                case GIVEN_UP -> {
                    dropDraws();
                    LOGGER.info(givenUp);
                }
                case NONE -> {
                }
            }
        }

        private void dropDraws() {
            recycle(opaque);
            recycle(blended);
        }

        // A moving suspension's copy slots end with the frame, so only rigid parts wait for the next flush.
        private static void keepRigid(List<Pending> queue) {
            int kept = 0;
            for (int i = 0, n = queue.size(); i < n; i++) {
                Pending pending = queue.get(i);
                if (pending.deformSource() != null) {
                    release(pending);
                } else {
                    queue.set(kept++, pending);
                }
            }
            queue.subList(kept, queue.size()).clear();
        }
    }

    // A level draw queued after the flush is drawn at the next one, a frame late.
    private static final DrawQueue LEVEL = new DrawQueue(OPAQUE_DEFERRED, DEFERRED, FEEDBACK_SOURCES, true,
            "Soundstage: a speaker's part arrived after the level had drawn its block entities and was skipped",
            "Soundstage: the level stopped reaching the point where speakers draw their cached geometry, so they are "
                    + "drawn another way for this world");

    // A pack's shadow pass has its own queue, since the level can queue before Iris draws the shadow map, as 26.3 does.
    // A late shadow is skipped: next frame it would land in that frame's map from this frame's sun.
    private static final DrawQueue SHADOW = new DrawQueue(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
            false, "Soundstage: a speaker's shadow arrived after the shadow pass had drawn and was skipped",
            "Soundstage: this Iris did not draw the speakers' shadows from their cached geometry, so they are "
                    + "drawn the slower way for this world");

    private static final List<Pending> ORDERED = new ArrayList<>();

    private static final DrawOrder DRAW_ORDER = new DrawOrder();

    private static final Map<RenderType, Integer> TYPE_INDEX = new IdentityHashMap<>();

    private static int typeIndex(RenderType type) {
        Integer index = TYPE_INDEX.get(type);
        if (index == null) {
            index = TYPE_INDEX.size();
            TYPE_INDEX.put(type, index);
        }
        return index;
    }

    private static int turnOf(Pending pending) {
        Matrix3f n = pending.normal();
        return DrawOrder.turn(n.m00(), n.m01(), n.m02(), n.m10(), n.m11(), n.m12(), n.m20(), n.m21(), n.m22());
    }

    // Opaque draws go by batch, then turn: a batch is set up once, and a turn lit once where lights bind on change.
    // Blended draws go by layer across block entities, then batch as queued: a layer's parts don't depend on order.
    private static List<Pending> inOrder(List<Pending> queue, boolean blended) {
        DRAW_ORDER.begin();
        for (Pending pending : queue) {
            DRAW_ORDER.add(blended ? pending.layer.ordinal() : 0, batchIndex(pending), blended ? 0 : pending.turn);
        }
        int[] placed = DRAW_ORDER.place();
        ORDERED.clear();
        for (int i = 0, n = DRAW_ORDER.count(); i < n; i++) ORDERED.add(queue.get(placed[i]));
        return ORDERED;
    }

    private static int batchIndex(Pending pending) {
        return typeIndex(pending.type()) * 2 + (drawnApart(pending) ? 1 : 0);
    }

    // Below 1.21.11 the displacement program draws a moving suspension from its own buffers, outside ArmaLib's batch.
    private static boolean drawnApart(Pending pending) {
        //? if <1.21.11 {
        return pending.deformSource() != null;
        //?} else {
        /*return false;
        *///?}
    }

    private static final List<RetainedMesh.Entry> BATCH = new ArrayList<>();

    private static final List<Pending> BATCH_DRAWS = new ArrayList<>();

    // From 1.21.11 the level pass pools by turn, so lights 26.3 can't make inside it fall back to the same turn's.
    // Elsewhere an entry keeps no lights a draw needs, and entries are reused in order, without allocating.
    //? if >=1.21.11 {
    /*private static final TurnPool<RetainedMesh.Entry> LEVEL_ENTRIES = TurnPool.byTurn(RetainedMesh.Entry::new);
    *///?} else {
    private static final TurnPool<RetainedMesh.Entry> LEVEL_ENTRIES = TurnPool.byPosition(RetainedMesh.Entry::new);
    //?}
    private static final TurnPool<RetainedMesh.Entry> SHADOW_ENTRIES = TurnPool.byPosition(RetainedMesh.Entry::new);
    // A glow reads no lights, so a camera-facing one, whose turn is new every frame, takes no group of its own.
    private static final TurnPool<RetainedMesh.Entry> GLOW_ENTRIES = TurnPool.byPosition(RetainedMesh.Entry::new);
    private static final float[] TURN = new float[9];

    private static TurnPool<RetainedMesh.Entry> entriesFor(Pending pending, TurnPool<RetainedMesh.Entry> entries) {
        //? if >=1.21.11 {
        /*return entries == LEVEL_ENTRIES && SoundstageRenderTypes.glow(pending.type()) ? GLOW_ENTRIES : entries;
        *///?} else {
        return entries;
        //?}
    }

    private static final IntConsumer TURN_STEP = i -> {
        Pending pending = BATCH_DRAWS.get(i);
        IrisCompat.turnEntry(pending.modelView(), pending.normal());
    };

    private static void drawInBatches(List<Pending> draws, boolean turned, TurnPool<RetainedMesh.Entry> entries) {
        Pending head = null;
        for (Pending pending : draws) head = batch(pending, head, turned, entries);
        flushBatch(head, turned);
    }

    // Under a pack the step sets the game's model-view to each entry's own, which the pack's normals come from.
    private static void flushBatch(Pending head, boolean turned) {
        if (head == null) return;
        RenderType type = SoundstageRenderTypes.retained(head.type());
        try {
            //? if <1.21.11 {
            if (drawnApart(head)) {
                drawApart(type);
                return;
            }
            //?}
            if (turned) IrisCompat.beginBatch(type);
            try {
                RetainedMesh.drawBatch(type, BATCH, turned ? TURN_STEP : null);
            } finally {
                if (turned) IrisCompat.endBatch();
            }
        } finally {
            BATCH.clear();
            BATCH_DRAWS.clear();
        }
    }

    // Adds a queued draw, first drawing the batch when the batch changes. Returns the batch's first draw.
    private static Pending batch(Pending pending, Pending head, boolean turned,
                                 TurnPool<RetainedMesh.Entry> entries) {
        DisplacementPass.Source source = pending.deformSource();
        if (source != null && source.isClosed()) return head;
        boolean apart = drawnApart(pending);
        RetainedMesh mesh = apart ? null : meshOf(pending);
        if (!apart && mesh == null) return head;
        if (head == null || head.type() != pending.type() || drawnApart(head) != apart) {
            flushBatch(head, turned);
            head = pending;
        }
        if (!apart) {
            Vector3f offset = source == null && pending.displacement() != 0f
                    ? pending.offset.set(0f, 0f, pending.displacement()) : null;
            int copy = source != null && source.displaced() ? pending.slot() : 0;
            RetainedMesh.Entry entry = entriesFor(pending, entries).take(pending.normal().get(TURN));
            BATCH.add(entry.set(mesh, pending.modelView(), pending.r(), pending.g(), pending.b(), 1f, offset, copy,
                    pending.normal()));
        }
        BATCH_DRAWS.add(pending);
        return head;
    }

    // A moving suspension draws its displaced copies, or its rest buffer before any travel is written.
    private static RetainedMesh meshOf(Pending pending) {
        //? if >=1.21.11 {
        /*DisplacementPass.Source source = pending.deformSource();
        if (source != null) return source.displaced() ? source.copies() : source.rest;
        *///?}
        return pending.buffer();
    }

    public static void flushDeferred() {
        flush(LEVEL);
    }

    // Iris's shadow pass has every entity and block entity in and has drawn none of them (IrisShadowRendererMixin).
    public static void flushShadowPass() {
        //? if <1.21.11 {
        // Iris draws its shadow map without culling; a no-cull type's clear would turn it on for the pack's entities.
        boolean culling = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        flush(SHADOW);
        if (!culling) RenderSystem.disableCull();
        //?} else {
        /*flush(SHADOW);
        *///?}
    }

    // Below 26.3 the level's glows wait for live geometry still to come, and flushBlended draws them: 26.1 and 26.2
    // draw a blended entity layer, such as a banner's pattern, after the solid features, where it would cover them.
    //? if >=26.3 {
    /*private static final boolean BLENDED_WITH_OPAQUE = true;
    *///?} else {
    private static final boolean BLENDED_WITH_OPAQUE = false;
    //?}

    private static void flush(DrawQueue queue) {
        queue.rule.flushed();
        boolean blended = BLENDED_WITH_OPAQUE;
        if (queue.opaque().isEmpty() && (!blended || queue.blended().isEmpty())) return;
        Object previousPhase = IrisCompat.enterBlockEntityPhase();
        boolean shadow = queue == SHADOW;
        TurnPool<RetainedMesh.Entry> entries = shadow ? SHADOW_ENTRIES : LEVEL_ENTRIES;
        try {
            if (!queue.feedback().isEmpty()) DisplacementPass.displaceAll(queue.feedback());
            boolean turned = IrisCompat.beginTurns(shadow);
            drawInBatches(inOrder(queue.opaque(), false), turned, entries);
            if (blended) drawInBatches(inOrder(queue.blended(), true), turned, entries);
        } finally {
            BATCH.clear();
            BATCH_DRAWS.clear();
            ORDERED.clear();
            recycle(queue.opaque());
            IrisCompat.restorePhase(previousPhase);
            if (blended) recycle(queue.blended());
        }
    }

    //? if <26.3 {
    // Glows wait for the live geometry still to come: block entity sheets, Iris's buffered source, from 1.21.11 the
    // dispatcher's submissions, and on 26.1 and 26.2 its blended ones.
    public static void flushBlended() {
        if (DEFERRED.isEmpty()) return;
        //? if <1.21.11 {
        // Under Fabulous! graphics the window's own framebuffer is bound here; the glows belong in the main target.
        boolean rebind = net.minecraft.client.Minecraft.useShaderTransparency();
        int bound = rebind ? com.mojang.blaze3d.platform.GlStateManager.getBoundFramebuffer() : 0;
        if (rebind) net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        //?}
        Object previousPhase = IrisCompat.enterBlockEntityPhase();
        try {
            drawInBatches(inOrder(DEFERRED, true), IrisCompat.beginTurns(false), LEVEL_ENTRIES);
        } finally {
            BATCH.clear();
            BATCH_DRAWS.clear();
            ORDERED.clear();
            IrisCompat.restorePhase(previousPhase);
            //? if <1.21.11 {
            if (rebind) {
                com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(
                        org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, bound);
            }
            //?}
            recycle(DEFERRED);
        }
    }

    private static boolean lateLogged;

    // Reached with glows still queued only when another mod's level renderer skipped the point that draws them.
    public static void flushBlendedLate() {
        if (!DEFERRED.isEmpty() && !lateLogged) {
            lateLogged = true;
            LOGGER.info("Soundstage draws its glows at the end of the level: another mod changed how the level "
                    + "is drawn, so water in front can hide them");
        }
        flushBlended();
    }

    //?}

    // The rest builder makes the bake; the live builder draws the part as it moves now, when nothing may be cached.
    public <C> void renderDisplaced(Object key, int light, float displacement, PoseStack poseStack,
                                    GeometrySink liveSink, C context, Builder<C> restBuilder,
                                    DisplacedBuilder<C> liveBuilder) {
        if (mustBuildLive()) {
            liveBuilder.build(poseStack, liveSink, context, light, displacement);
            return;
        }
        if (mustReplay(liveSink) || !SoundstageRenderTypes.spiderShaderReady()) {
            if (mayDefer(liveSink)) {
                Baked split = cached(key, light, Form.SPLIT, context, restBuilder);
                // Without the displacement pass the whole driver rests: the suspension is never bent on the CPU.
                boolean moves = deformReady(split);
                deferTranslated(split, poseStack.last(), moves ? displacement : 0f);
                if (moves) {
                    deferDeformed(split, poseStack.last(), displacement);
                } else {
                    deferRest(split, poseStack.last());
                }
            } else {
                replay(cached(key, light, Form.RECORDED, context, restBuilder), poseStack.last(), liveSink,
                        displacement, 1f, 1f, 1f);
            }
            return;
        }
        Baked baked = cached(key, light, Form.BUFFERS, context, restBuilder);
        if (!loggedDisplacedOnGpu) {
            loggedDisplacedOnGpu = true;
            LOGGER.info("Soundstage: driver suspension drawn by the displacement program");
        }
        drawBuffers(baked, poseStack.last(), displacement, mayDefer(liveSink));
    }

    private static boolean loggedDisplacedOnGpu;

    // Every deforming part needs its source before any of them moves, so a driver never bends half its suspension.
    private static boolean deformReady(Baked baked) {
        if (!DisplacementPass.isUsable()) return false;
        for (Map.Entry<RenderType, List<Vertex>> entry : baked.lifted.entrySet()) {
            List<Vertex> vertices = entry.getValue();
            if (vertices.isEmpty()) continue;
            if (baked.noDeformSource.contains(entry.getKey())) return false;
            DisplacementPass.Source source = baked.deformSources.get(entry.getKey());
            if (source == null) {
                source = uploadDeformSource(SoundstageRenderTypes.undisplaced(entry.getKey()), vertices);
                if (source == null) {
                    baked.noDeformSource.add(entry.getKey());
                    return false;
                }
                baked.deformSources.put(entry.getKey(), source);
                MeshCache.reweigh(baked);
            }
            if (source.isClosed()) return false;
        }
        return true;
    }

    private static void deferDeformed(Baked baked, PoseStack.Pose pose, float displacement) {
        for (Map.Entry<RenderType, List<Vertex>> entry : baked.lifted.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            RenderType type = SoundstageRenderTypes.undisplaced(entry.getKey());
            DisplacementPass.Source source = baked.deformSources.get(entry.getKey());
            Pending queued = pending(type, null, pose, 1f, 1f, 1f);
            queued.deformSource = source;
            queued.displacement = displacement;
            // Room for another travel re-uploads the copies, so the bake is weighed again.
            long held = source.bytes();
            queued.slot = source.slotFor(displacement);
            if (source.bytes() != held) MeshCache.reweigh(baked);
            enqueue(queued);
        }
    }

    private static void deferRest(Baked baked, PoseStack.Pose pose) {
        for (Map.Entry<RenderType, List<Vertex>> entry : baked.lifted.entrySet()) {
            List<Vertex> vertices = entry.getValue();
            if (vertices.isEmpty()) continue;
            RenderType type = SoundstageRenderTypes.undisplaced(entry.getKey());
            RetainedMesh rest = baked.restDeforming.get(entry.getKey());
            if (rest == null) {
                rest = uploadRest(type, vertices);
                if (rest == null) continue;
                baked.restDeforming.put(entry.getKey(), rest);
                MeshCache.reweigh(baked);
            }
            enqueue(pending(type, rest, pose, 1f, 1f, 1f));
        }
    }

    private static RetainedMesh uploadRest(RenderType type, List<Vertex> vertices) {
        return uploadRest(type, vertices, "soundstage rest suspension", 1);
    }

    private static RetainedMesh uploadRest(RenderType type, List<Vertex> vertices, String label, int copies) {
        BakeBuilder bake = new BakeBuilder(type);
        try {
            VertexConsumer builder = bake.consumer();
            for (Vertex v : vertices) {
                builder.addVertex(v.x, v.y, v.z)
                        .setColor(v.r, v.g, v.b, v.a)
                        .setUv(v.u, v.vCoord)
                        .setUv1(NoOverlay.U, NoOverlay.V)
                        .setUv2(v.lightU, v.lightV)
                        .setNormal(v.nx, v.ny, v.nz);
            }
            MeshData mesh = bake.build();
            return mesh == null ? null : RetainedMesh.upload(label, mesh, copies);
        } finally {
            bake.close();
        }
    }

    //? if >=1.21.11 {
    /*private static DisplacementPass.Source uploadDeformSource(RenderType type, List<Vertex> vertices) {
        float[] weights = new float[vertices.size()];
        int[] codes = new int[vertices.size()];
        for (int i = 0; i < weights.length; i++) {
            Vertex v = vertices.get(i);
            codes[i] = v.overlayV;
            weights[i] = v.overlayV >= WooferKinematics.SURROUND_CODE_BASE ? 0f : v.overlayU / 255f;
        }
        com.mojang.blaze3d.vertex.VertexFormat format = type.format();
        //? if >=26.2 {
        /^int positionOffset = format.getElement("Position").offset();
        var normalElement = format.getElement("Normal");
        int normalOffset = normalElement != null ? normalElement.offset() : -1;
        ^///?} else {
        int positionOffset = format.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.POSITION);
        int normalOffset = format.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.NORMAL);
        //?}
        try {
            return DisplacementPass.create(copies -> {
                RetainedMesh mesh = uploadRest(type, vertices, copies == 1 ? "soundstage rest suspension"
                        : "soundstage displaced suspension", copies);
                if (mesh == null) throw new IllegalStateException("no deforming vertices to upload");
                return mesh;
            }, weights, codes, format.getVertexSize(), positionOffset, normalOffset);
        } catch (Throwable t) {
            LOGGER.warn("Soundstage: could not hand a suspension to the displacement pass; it is drawn at rest", t);
            return null;
        }
    }
    *///?}

    //? if <1.21.11 {
    // A run of moving suspensions of one type, in that type's render state, as a batch is.
    private static void drawApart(RenderType type) {
        type.setupRenderState();
        try {
            for (int i = 0, n = BATCH_DRAWS.size(); i < n; i++) {
                Pending pending = BATCH_DRAWS.get(i);
                RenderSystem.setShaderColor(pending.r(), pending.g(), pending.b(), 1.0f);
                drawDisplaced(pending);
            }
        } finally {
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            com.mojang.blaze3d.vertex.VertexBuffer.unbind();
            type.clearRenderState();
        }
    }

    private static void drawDisplaced(Pending pending) {
        DisplacementPass.Source source = pending.deformSource();
        if (source.isClosed()) return;
        boolean displaced = source.displaced();
        net.minecraft.client.renderer.ShaderInstance shader = RenderSystem.getShader();
        if (shader == null) {
            DisplacementPass.unbind();
            return;
        }
        int indexCount = source.vertexCount / 4 * 6;
        var sequential = RenderSystem.getSequentialBuffer(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
        DisplacementPass.bindForDraw(source, pending.slot(), displaced);
        sequential.bind(indexCount);
        RetainedMesh.prepareShader(shader, com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, pending.modelView(),
                pending.normal());
        shader.apply();
        int baseVertex = DisplacementPass.baseVertex(source, pending.slot(), displaced);
        DisplacementPass.drawElementsBaseVertex(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS.asGLMode,
                indexCount, sequential.type().asGLType, baseVertex);
        shader.clear();
        DisplacementPass.unbind();
    }
    //?}

    //? if <1.21.11 {
    private static DisplacementPass.Source uploadDeformSource(RenderType type, List<Vertex> vertices) {
        BakeBuilder bake = new BakeBuilder(type);
        MeshData mesh = null;
        try {
            VertexConsumer builder = bake.consumer();
            float[] weights = new float[vertices.size()];
            int[] codes = new int[vertices.size()];
            int i = 0;
            for (Vertex v : vertices) {
                codes[i] = v.overlayV;
                weights[i] = v.overlayV >= WooferKinematics.SURROUND_CODE_BASE ? 0f : v.overlayU / 255f;
                i++;
                builder.addVertex(v.x, v.y, v.z)
                        .setColor(v.r, v.g, v.b, v.a)
                        .setUv(v.u, v.vCoord)
                        .setUv1(NoOverlay.U, NoOverlay.V)
                        .setUv2(v.lightU, v.lightV)
                        .setNormal(v.nx, v.ny, v.nz);
            }
            mesh = bake.build();
            if (mesh == null) return null;
            return DisplacementPass.create(mesh, weights, codes);
        } catch (Throwable t) {
            LOGGER.warn("Soundstage: could not upload a displacement source; the suspension is drawn at rest", t);
            return null;
        } finally {
            if (mesh != null) free(mesh);
            bake.close();
        }
    }
    //?}

    // `displacement` moves the suspension along the cone's axis; NaN draws a bake with none.
    void drawBuffers(Baked baked, PoseStack.Pose pose, float displacement, boolean deferred) {
        Matrix4f modelView = DRAW_MATRIX.set(RenderSystem.getModelViewMatrix()).mul(pose.pose());
        Vector3f offset = Float.isNaN(displacement) ? null : DISPLACEMENT.set(0f, 0f, displacement);
        //? if <1.21.11 {
        if (offset != null) SoundstageRenderTypes.setSpiderDisplacement(offset.z);
        //?}
        for (Map.Entry<RenderType, RetainedMesh> entry : baked.buffers.entrySet()) {
            RenderType type = entry.getKey();
            //? if >=1.21.11 {
            /*if (deferred) {
                Pending queued = pending(type, entry.getValue(), pose, 1f, 1f, 1f);
                queued.displacement = offset == null ? 0f : offset.z;
                enqueue(queued);
                continue;
            }
            *///?}
            entry.getValue().draw(SoundstageRenderTypes.retained(type), modelView, 1f, 1f, 1f, 1f, offset, 0,
                    pose.normal());
        }
    }

    private void replay(Baked baked, PoseStack.Pose pose, GeometrySink liveSink) {
        replay(baked, pose, liveSink, Float.NaN, 1f, 1f, 1f);
    }

    private void replay(Baked baked, PoseStack.Pose pose, GeometrySink liveSink, float displacement,
                        float tintR, float tintG, float tintB) {
        boolean displaced = !Float.isNaN(displacement);
        for (Map.Entry<RenderType, List<Vertex>> entry : baked.recorded.entrySet()) {
            List<Vertex> vertices = entry.getValue();
            if (vertices.isEmpty()) continue;
            RenderType type = displaced
                    ? SoundstageRenderTypes.undisplaced(entry.getKey())
                    : entry.getKey();
            // A shadow map needs only depth, so its replay moves vertices along their weight; any other replay draws
            // the suspension at rest, since it is never bent on the CPU.
            float travel = displaced && IrisCompat.isRenderingShadows() ? displacement : 0f;
            liveSink.emit(type, new Replay(vertices, displaced, travel, tintR, tintG, tintB));
        }
    }

    // Its own emitter per submit: 26.3 runs the emitter later in the frame, after every speaker has submitted.
    // The tint scales the recorded colour as the bake's live tint would, so a tinted replay needs no wrapper.
    private record Replay(List<Vertex> vertices, boolean displaced, float travel, float tintR, float tintG,
                          float tintB) implements GeometrySink.Emitter {
        @Override
        public void accept(PoseStack.Pose emitPose, VertexConsumer consumer) {
            float lastNx = Float.NaN, lastNy = Float.NaN, lastNz = Float.NaN;
            boolean tinted = tintR != 1f || tintG != 1f || tintB != 1f;
            for (int i = 0, n = vertices.size(); i < n; i++) {
                Vertex v = vertices.get(i);
                float nx = v.nx, ny = v.ny, nz = v.nz;
                float z = displaced ? v.z + v.overlayU / 255f * travel : v.z;
                int r = tinted ? Math.round(v.r * tintR) : v.r;
                int g = tinted ? Math.round(v.g * tintG) : v.g;
                int b = tinted ? Math.round(v.b * tintB) : v.b;
                consumer.addVertex(emitPose.pose(), v.x, v.y, z)
                        .setColor(r, g, b, v.a)
                        .setUv(v.u, v.vCoord)
                        .setUv1(displaced ? NoOverlay.U : v.overlayU,
                                displaced ? NoOverlay.V : v.overlayV)
                        .setUv2(v.lightU, v.lightV);
                if (nx != lastNx || ny != lastNy || nz != lastNz) {
                    emitPose.transformNormal(nx, ny, nz, REPLAY_NORMAL);
                    lastNx = nx;
                    lastNy = ny;
                    lastNz = nz;
                }
                consumer.setNormal(REPLAY_NORMAL.x(), REPLAY_NORMAL.y(), REPLAY_NORMAL.z());
            }
        }
    }

    private static long bakeCount;

    <C> Baked bake(C context, Builder<C> builder, int light, Form form) {
        bakeCount++;
        Baked baked = new Baked();
        PoseStack scratch = new PoseStack();
        if (form == Form.RECORDED) {
            GeometrySink recordingSink = new GeometrySink() {
                @Override
                public void emit(RenderType type, Emitter body) {
                    body.accept(scratch.last(),
                            new Recorder(baked.recorded.computeIfAbsent(type, t -> new ArrayList<>())));
                }

                @Override
                public void emitBlockModel(RenderType type, BlockState state, int light, int overlay) {
                    throw new UnsupportedOperationException("Baked block models are not cached static geometry.");
                }
            };
            baking++;
            try {
                builder.build(scratch, recordingSink, context, light);
            } finally {
                baking--;
            }
            return baked;
        }

        Map<RenderType, BakeBuilder> active = new LinkedHashMap<>();
        try {
            GeometrySink bakingSink = new GeometrySink() {
                @Override
                public void emit(RenderType type, Emitter body) {
                    VertexConsumer buffer = active.computeIfAbsent(type, BakeBuilder::new).consumer();
                    if (form == Form.SPLIT) {
                        QuadSplitter splitter = new QuadSplitter(buffer,
                                baked.lifted.computeIfAbsent(type, t -> new ArrayList<>()));
                        body.accept(scratch.last(), splitter);
                        splitter.finish();
                    } else {
                        body.accept(scratch.last(), buffer);
                    }
                }

                @Override
                public void emitBlockModel(RenderType type, BlockState state, int light, int overlay) {
                    throw new UnsupportedOperationException("Baked block models are not cached static geometry.");
                }
            };
            baking++;
            try {
                builder.build(scratch, bakingSink, context, light);
            } finally {
                baking--;
            }
            for (Map.Entry<RenderType, BakeBuilder> entry : active.entrySet()) {
                MeshData mesh = entry.getValue().build();
                if (mesh == null) continue;
                baked.buffers.put(entry.getKey(), RetainedMesh.upload("soundstage static mesh", mesh));
            }
            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug("StaticMesh bake {} split across {} render types: {}",
                        bakeCount, baked.buffers.size(), baked.buffers.keySet());
            }
        } finally {
            active.values().forEach(BakeBuilder::close);
        }
        return baked;
    }

    private static final class Vertex {
        float x, y, z;
        int r = 255, g = 255, b = 255, a = 255;
        float u, vCoord;
        int overlayU, overlayV;
        int lightU, lightV;
        float nx, ny, nz;
    }

    private static final class QuadSplitter extends ForwardingVertexConsumer {
        private final VertexConsumer buffer;
        private final List<Vertex> lifted;
        private final Vertex[] quad = new Vertex[4];
        private int held;

        QuadSplitter(VertexConsumer buffer, List<Vertex> lifted) {
            super(null);
            this.buffer = buffer;
            this.lifted = lifted;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (held == 4) flush();
            Vertex vertex = new Vertex();
            vertex.x = x;
            vertex.y = y;
            vertex.z = z;
            quad[held++] = vertex;
            return this;
        }

        private Vertex current() {
            return quad[held - 1];
        }

        void finish() {
            if (held == 4) flush();
        }

        private void flush() {
            held = 0;
            boolean rigid = true;
            for (Vertex v : quad) {
                if (v.overlayU != RIGID_WEIGHT || v.overlayV != 0) {
                    rigid = false;
                    break;
                }
            }
            if (!rigid) {
                Collections.addAll(lifted, quad);
                return;
            }
            for (Vertex v : quad) {
                buffer.addVertex(v.x, v.y, v.z)
                        .setColor(v.r, v.g, v.b, v.a)
                        .setUv(v.u, v.vCoord)
                        .setUv1(NoOverlay.U, NoOverlay.V)
                        .setUv2(v.lightU, v.lightV)
                        .setNormal(v.nx, v.ny, v.nz);
            }
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            Vertex v = current();
            v.r = r;
            v.g = g;
            v.b = b;
            v.a = a;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            current().u = u;
            current().vCoord = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            current().overlayU = u;
            current().overlayV = v;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            current().lightU = u;
            current().lightV = v;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            current().nx = x;
            current().ny = y;
            current().nz = z;
            return this;
        }
    }

    private static final int RIGID_WEIGHT = 255;

    private static final class Recorder extends ForwardingVertexConsumer {
        private final List<Vertex> vertices;
        private Vertex current;

        Recorder(List<Vertex> vertices) {
            super(null);
            this.vertices = vertices;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            current = new Vertex();
            current.x = x;
            current.y = y;
            current.z = z;
            vertices.add(current);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            current.r = r;
            current.g = g;
            current.b = b;
            current.a = a;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            current.u = u;
            current.vCoord = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            current.overlayU = u;
            current.overlayV = v;
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            current.lightU = u;
            current.lightV = v;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            current.nx = x;
            current.ny = y;
            current.nz = z;
            return this;
        }
    }
}
