package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix3fc;
import org.joml.Matrix4fc;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.util.Arrays;
*///?}

public final class IrisCompat {

    private static final Logger LOGGER = LoggerFactory.getLogger(IrisCompat.class);

    private static final String API_CLASS = "net.irisshaders.iris.api.v0.IrisApi";

    private static final Method IN_USE = resolveInUse();
    private static final Object API = resolveApi();

    private static volatile boolean failed = false;

    private IrisCompat() {
    }

    // Asked for every cached draw; the reflective call is made once a drawn frame.
    private static long askedFrame = Long.MIN_VALUE;
    private static boolean inUseThisFrame;

    public static boolean isShaderPackInUse() {
        if (IN_USE == null || API == null || failed) return false;
        long frame = ClientAudioReceiver.renderFrame();
        if (frame == askedFrame) return inUseThisFrame;
        try {
            boolean inUse = (Boolean) IN_USE.invoke(API);
            if (inUse && !copiesApplied) applyCopies();
            inUseThisFrame = inUse;
            askedFrame = frame;
            return inUse;
        } catch (Throwable t) {
            failed = true;
            LOGGER.warn("Iris shader-pack query failed; assuming no pack for the rest of the session", t);
            return false;
        }
    }

    private static final List<Object[]> COPIES = new ArrayList<>();
    private static boolean copiesApplied;

    public static synchronized void drawLike(Object vanilla, Object ours) {
        COPIES.add(new Object[]{vanilla, ours});
        copiesApplied = false;
    }

    private static synchronized void applyCopies() {
        copiesApplied = true;
        if (COPIES.isEmpty()) return;
        // A copy keeps Iris's choice per phase, the block-entity program inside that phase.
        // The public assignment fixes one program for every phase, and the tube glow loses its bloom.
        Method copy = findCopyPipeline();
        if (copy == null) {
            //? if >=1.21.11 {
            /*assignAsTranslucent();
            *///?} else {
            LOGGER.warn("Iris has no IrisPipelines.copyPipeline; Soundstage's own pipelines draw with vanilla's "
                    + "programs under a pack");
            //?}
            return;
        }
        try {
            for (Object[] pair : COPIES) copy.invoke(null, pair[0], pair[1]);
            LOGGER.info("Soundstage: Iris draws {} of Soundstage's pipelines as the vanilla pipelines they copy",
                    COPIES.size());
        } catch (Throwable t) {
            LOGGER.warn("Iris pipeline mapping failed; Soundstage's own pipelines draw with vanilla's programs under "
                    + "a pack", t);
        }
    }

    private static Method findCopyPipeline() {
        try {
            for (Method method : Class.forName("net.irisshaders.iris.pipeline.IrisPipelines").getMethods()) {
                if (method.getName().equals("copyPipeline") && method.getParameterCount() == 2) return method;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    //? if >=1.21.11 {
    /*private static void assignAsTranslucent() {
        try {
            Class<?> program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object translucent = null;
            for (Object constant : program.getEnumConstants()) {
                if ("ENTITIES_TRANSLUCENT".equals(((Enum<?>) constant).name())) translucent = constant;
            }
            Method assign = null;
            for (Method method : Class.forName(API_CLASS).getMethods()) {
                if (method.getName().equals("assignPipeline") && method.getParameterCount() == 2) assign = method;
            }
            if (translucent == null || assign == null) {
                LOGGER.warn("Iris offers no way to assign a pipeline;"
                        + " Soundstage's own pipelines draw plain under a pack");
                return;
            }
            for (Object[] pair : COPIES) assign.invoke(API, pair[1], translucent);
            LOGGER.info("Soundstage: Iris draws {} of Soundstage's pipelines as translucent entities", COPIES.size());
        } catch (Throwable t) {
            LOGGER.warn("Iris pipeline assignment failed; Soundstage's own pipelines draw plain under a pack", t);
        }
    }
    *///?}

    private static final Field BYPASS = resolveBypass();

    private static volatile boolean bypassFailed = false;

    public static boolean beginBypass() {
        if (BYPASS == null || bypassFailed) return false;
        try {
            boolean previous = BYPASS.getBoolean(null);
            BYPASS.setBoolean(null, true);
            return previous;
        } catch (Throwable t) {
            bypassFailed = true;
            LOGGER.warn("Iris override bypass failed; Iris may report Soundstage's picture passes as missing programs",
                    t);
            return false;
        }
    }

    public static void endBypass(boolean previous) {
        if (BYPASS == null || bypassFailed) return;
        try {
            BYPASS.setBoolean(null, previous);
        } catch (Throwable t) {
            bypassFailed = true;
        }
    }

    private static Field resolveBypass() {
        try {
            Field field = Class.forName("net.irisshaders.iris.vertices.ImmediateState").getField("bypass");
            return field.getType() == boolean.class ? field : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // A method handle, not a reflective call: it is asked for every cached draw, in and out of the shadow pass.
    private static final MethodHandle SHADOWS_ACTIVE = resolveShadowsActive();

    private static volatile boolean shadowQueryFailed = false;

    static boolean isRenderingShadows() {
        if (SHADOWS_ACTIVE == null || API == null || shadowQueryFailed) return false;
        try {
            return (boolean) SHADOWS_ACTIVE.invokeExact();
        } catch (Throwable t) {
            shadowQueryFailed = true;
            LOGGER.warn("Iris shadow-pass query failed; assuming no shadow pass for the rest of the session", t);
            return false;
        }
    }

    //? if >=1.21.11 {
    /*private static final Matrix4f TURN_INVERSE = new Matrix4f();
    private static final Matrix3f TURN_NORMAL = new Matrix3f();
    private static final float[] TURN_VALUES = new float[16];
    private static final float[] TURN_NORMAL_VALUES = new float[9];
    // The inverse model-view holds the position too, so a program keeps its uniforms only for the same model-view.
    private static final Matrix4f HELD = new Matrix4f();
    private static final int UNKNOWN = -1;
    // A pack's shadow pass draws a pipeline with another program, so each pass keeps the programs it found.
    private static final Programs LEVEL_PROGRAMS = new Programs();
    private static final Programs SHADOW_PROGRAMS = new Programs();
    private static Programs programs = LEVEL_PROGRAMS;
    private static int batchSlot = UNKNOWN;
    private static int drawnSlot = UNKNOWN;
    private static boolean firstOfBatch;

    // The program each pipeline draws with, found once right after its first draw, and its two uniforms.
    private static final class Programs {
        private Object[] pipeline = new Object[8];
        private int[] program = new int[8];
        private int[] normal = new int[8];
        private int[] inverse = new int[8];
        private int size;
        private WeakReference<Object> pack = new WeakReference<>(null);

        // A relinked program can keep its id, so what was found follows the pack's pipeline object, new on each reload.
        // A lookup answering null keeps it, since a reload's next pipeline is new; one that cannot answer drops it.
        void forPack(Object current, boolean answered) {
            if (answered && (current == null || current == pack.get())) return;
            forget();
            pack = new WeakReference<>(current);
        }

        void forget() {
            Arrays.fill(pipeline, 0, size, null);
            size = 0;
        }

        int slotOf(Object key) {
            for (int i = 0; i < size; i++) {
                if (pipeline[i] == key) return i;
            }
            if (size == pipeline.length) {
                int grown = size * 2;
                pipeline = Arrays.copyOf(pipeline, grown);
                program = Arrays.copyOf(program, grown);
                normal = Arrays.copyOf(normal, grown);
                inverse = Arrays.copyOf(inverse, grown);
            }
            pipeline[size] = key;
            program[size] = UNKNOWN;
            normal[size] = -1;
            inverse[size] = -1;
            return size++;
        }

        // Right after a draw on the slot's pipeline, while its program is still the one bound. No program bound
        // leaves the slot to be found again.
        void locate(int slot) {
            int id = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            if (id == 0) return;
            program[slot] = id;
            normal[slot] = GL20.glGetUniformLocation(id, "iris_NormalMat");
            inverse[slot] = GL20.glGetUniformLocation(id, "iris_ModelViewMatInverse");
        }

        // 26.3 binds a pipeline only when it changes: after a batch on the same program, Iris does not set it up again.
        boolean keeps(int bound, int batch) {
            if (bound == UNKNOWN) return false;
            return bound == batch || program[batch] != UNKNOWN && program[batch] == program[bound];
        }
    }

    // Under a pack each entry's turn is set by hand (turnEntry); answers whether this flush does that.
    static boolean beginTurns(boolean shadow) {
        if (!isShaderPackInUse()) return false;
        Object pack;
        boolean answered = GET_PIPELINE_MANAGER != null && GET_PIPELINE != null;
        try {
            pack = currentPipeline();
        } catch (Exception e) {
            pack = null;
            answered = false;
        }
        programs = shadow ? SHADOW_PROGRAMS : LEVEL_PROGRAMS;
        programs.forPack(pack, answered);
        drawnSlot = UNKNOWN;
        return true;
    }

    static void beginBatch(RenderType type) {
        RenderSystem.getModelViewStack().pushMatrix();
        batchSlot = programs.slotOf(type.pipeline());
        firstOfBatch = true;
    }

    // From 1.21.11 Iris sets a pack's normal matrix from the game's model-view only when a pass binds the program,
    // so an entry drawn on a program that is already bound is given that matrix and its inverse directly.
    static void turnEntry(Matrix4fc modelView, Matrix3fc normal) {
        RenderSystem.getModelViewStack().set(modelView);
        Programs found = programs;
        int bound = drawnSlot;
        if (bound != UNKNOWN && found.program[bound] == UNKNOWN) found.locate(bound);
        if (firstOfBatch) {
            firstOfBatch = false;
            drawnSlot = batchSlot;
            if (!found.keeps(bound, batchSlot)) {
                HELD.set(modelView);
                return;
            }
        }
        if (HELD.equals(modelView, 0f)) return;
        modelView.invert(TURN_INVERSE);
        if (found.normal[bound] >= 0) {
            GL20.glUniformMatrix3fv(
                    found.normal[bound], false, TURN_INVERSE.transpose3x3(TURN_NORMAL).get(TURN_NORMAL_VALUES));
        }
        if (found.inverse[bound] >= 0) {
            GL20.glUniformMatrix4fv(found.inverse[bound], false, TURN_INVERSE.get(TURN_VALUES));
        }
        HELD.set(modelView);
    }

    static void endBatch() {
        RenderSystem.getModelViewStack().popMatrix();
        if (!firstOfBatch && programs.program[batchSlot] == UNKNOWN) programs.locate(batchSlot);
    }

    // A reload compiles the game's pipelines again, so a pipeline that failed before may draw with a program now.
    static void forgetPrograms() {
        LEVEL_PROGRAMS.forget();
        SHADOW_PROGRAMS.forget();
    }
    *///?} else {
    // Below 1.21.11 a pack's program takes each draw's own model-view, so no entry is turned by hand.
    static boolean beginTurns(boolean shadow) {
        return false;
    }

    static void beginBatch(RenderType type) {
    }

    static void turnEntry(Matrix4fc modelView, Matrix3fc normal) {
    }

    static void endBatch() {
    }

    static void forgetPrograms() {
    }
    //?}

    static Object enterBlockEntityPhase() {
        if (BLOCK_ENTITY_PHASE == null || GET_PHASE == null || SET_PHASE == null || phaseFailed) return null;
        try {
            Object pipeline = currentPipeline();
            if (pipeline == null) return null;
            Object previous = GET_PHASE.invoke(pipeline);
            if (previous == BLOCK_ENTITY_PHASE) return null;
            SET_PHASE.invoke(pipeline, BLOCK_ENTITY_PHASE);
            return previous;
        } catch (Throwable t) {
            phaseFailed = true;
            LOGGER.warn(
                    "Iris phase override failed; cached geometry will shade as an entity for the rest of the session",
                    t);
            return null;
        }
    }

    static void restorePhase(Object previous) {
        if (previous == null || SET_PHASE == null || phaseFailed) return;
        try {
            Object pipeline = currentPipeline();
            if (pipeline != null) SET_PHASE.invoke(pipeline, previous);
        } catch (Throwable t) {
            phaseFailed = true;
            LOGGER.warn("Iris phase restore failed; leaving the phase alone for the rest of the session", t);
        }
    }

    private static Object currentPipeline() throws Exception {
        if (GET_PIPELINE_MANAGER == null || GET_PIPELINE == null) return null;
        Object manager = GET_PIPELINE_MANAGER.invoke(null);
        return manager == null ? null : GET_PIPELINE.invoke(manager);
    }

    private static volatile boolean phaseFailed = false;

    private static final Method GET_PIPELINE_MANAGER = resolve("net.irisshaders.iris.Iris", "getPipelineManager");
    private static final Method GET_PIPELINE =
            resolve("net.irisshaders.iris.pipeline.PipelineManager", "getPipelineNullable");
    private static final Method GET_PHASE =
            resolve("net.irisshaders.iris.pipeline.WorldRenderingPipeline", "getPhase");
    private static final Method SET_PHASE = resolveSetPhase();
    private static final Object BLOCK_ENTITY_PHASE = resolveBlockEntityPhase();

    private static Method resolve(String className, String method) {
        try {
            return Class.forName(className).getMethod(method);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method resolveSetPhase() {
        try {
            Class<?> phase = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPhase");
            return Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPipeline")
                    .getMethod("setPhase", phase);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object resolveBlockEntityPhase() {
        try {
            Class<?> phase = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPhase");
            for (Object constant : phase.getEnumConstants()) {
                if ("BLOCK_ENTITIES".equals(((Enum<?>) constant).name())) return constant;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static MethodHandle resolveShadowsActive() {
        try {
            if (API == null) return null;
            Method method = Class.forName(API_CLASS).getMethod("isRenderingShadowPass");
            return MethodHandles.publicLookup().unreflect(method).bindTo(API)
                    .asType(MethodType.methodType(boolean.class));
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method resolveInUse() {
        try {
            return Class.forName(API_CLASS).getMethod("isShaderPackInUse");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object resolveApi() {
        try {
            return Class.forName(API_CLASS).getMethod("getInstance").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    // Iris's internal names move between versions: say once which this Iris lacks, since a missing one only degrades.
    static {
        if (API != null && (BYPASS == null || SHADOWS_ACTIVE == null || GET_PIPELINE == null || GET_PHASE == null
                || SET_PHASE == null || BLOCK_ENTITY_PHASE == null)) {
            LOGGER.info("Soundstage: this Iris lacks some of what Soundstage uses with shader packs (pack bypass {}, "
                            + "shadow pass {}, pipeline {}, block entity phase {}); those parts are left out",
                    BYPASS != null, SHADOWS_ACTIVE != null, GET_PIPELINE != null,
                    GET_PHASE != null && SET_PHASE != null && BLOCK_ENTITY_PHASE != null);
        }
    }
}
