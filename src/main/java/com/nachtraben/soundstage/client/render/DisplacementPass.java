package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.CopySlots;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.armadeus.armalib.platform.client.render.RenderBackend;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class DisplacementPass {

    private static boolean usable = true;

    private static final int TRAVELS_PER_DRAW = 64;

    private static final FloatBuffer TRAVEL_UPLOAD = BufferUtils.createFloatBuffer(TRAVELS_PER_DRAW);

    private static final Map<Long, Program> PROGRAMS = new HashMap<>();

    private static boolean loggedFirstPass;

    private DisplacementPass() {
    }

    static boolean isUsable() {
        return usable && RenderBackend.isOpenGl();
    }

    static final class Source implements AutoCloseable {
        final int vertexCount;
        final int stride;
        final int positionOffset;
        final int normalOffset;
        final int weightBuffer;
        final int codeBuffer;
        private int feedbackVao;
        private final CopySlots slots = new CopySlots();
        private boolean displaced;
        private boolean closed;
        //? if >=1.21.11 {
        /*final dev.armadeus.armalib.render.RetainedMesh rest;
        private final java.util.function.IntFunction<dev.armadeus.armalib.render.RetainedMesh> uploader;
        private dev.armadeus.armalib.render.RetainedMesh copies;

        private Source(dev.armadeus.armalib.render.RetainedMesh rest, int weightBuffer, int codeBuffer, int stride,
                int positionOffset, int normalOffset,
                java.util.function.IntFunction<dev.armadeus.armalib.render.RetainedMesh> uploader) {
            this.rest = rest;
            this.vertexCount = rest.vertexCount();
            this.stride = stride;
            this.positionOffset = positionOffset;
            this.normalOffset = normalOffset;
            this.weightBuffer = weightBuffer;
            this.codeBuffer = codeBuffer;
            this.uploader = uploader;
        }

        int slotFor(float travel) {
            int slot = slots.slotFor(travel);
            if (copies == null || copies.copies() != slots.capacity()) {
                if (copies != null) copies.close();
                copies = uploader.apply(slots.capacity());
            }
            return slot;
        }

        dev.armadeus.armalib.render.RetainedMesh copies() {
            return copies;
        }

        private int restBuffer() {
            return rest.glVertexBuffer();
        }

        private int copiesBuffer() {
            return copies == null ? 0 : copies.glVertexBuffer();
        }

        private int copyCount() {
            return copies == null ? 0 : copies.copies();
        }

        private void closeVertices() {
            rest.close();
            if (copies != null) copies.close();
            copies = null;
        }
        *///?} else {
        final int restVbo;
        final VertexFormat format;
        private int copiesVbo;
        private int copiesCapacity;
        private int drawVao;
        private int restVao;

        private Source(int restVbo, int weightBuffer, int codeBuffer, int vertexCount, VertexFormat format,
                       int positionOffset, int normalOffset) {
            this.restVbo = restVbo;
            this.weightBuffer = weightBuffer;
            this.codeBuffer = codeBuffer;
            this.vertexCount = vertexCount;
            this.stride = format.getVertexSize();
            this.positionOffset = positionOffset;
            this.normalOffset = normalOffset;
            this.format = format;
        }

        int slotFor(float travel) {
            int slot = slots.slotFor(travel);
            if (copiesVbo == 0 || copiesCapacity != slots.capacity()) resizeCopies(slots.capacity());
            return slot;
        }

        private void resizeCopies(int capacity) {
            int previous = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            int fresh = GL15.glGenBuffers();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, fresh);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, (long) capacity * vertexCount * stride, GL15.GL_STREAM_COPY);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
            if (copiesVbo != 0) GL15.glDeleteBuffers(copiesVbo);
            copiesVbo = fresh;
            copiesCapacity = capacity;
            if (drawVao != 0) {
                GL30.glDeleteVertexArrays(drawVao);
                drawVao = 0;
            }
        }

        private int formatVao(int buffer) {
            int vao = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
            int index = 0;
            for (VertexFormatElement element : format.getElements()) {
                //? if >=1.21 {
                int offset = format.getOffset(element);
                //?} else {
                /*int offset = offsetOf(format, element);
                if (element.getUsage() == VertexFormatElement.Usage.PADDING) {
                    index++;
                    continue;
                }
                *///?}
                setupElement(element, index, offset, stride);
                GL20.glEnableVertexAttribArray(index);
                index++;
            }
            GL30.glBindVertexArray(0);
            return vao;
        }

        int drawVao() {
            if (drawVao == 0) drawVao = formatVao(copiesVbo);
            return drawVao;
        }

        int restVao() {
            if (restVao == 0) restVao = formatVao(restVbo);
            return restVao;
        }

        private int restBuffer() {
            return restVbo;
        }

        private int copiesBuffer() {
            return copiesVbo;
        }

        private int copyCount() {
            return copiesCapacity;
        }

        private void closeVertices() {
            if (drawVao != 0) GL30.glDeleteVertexArrays(drawVao);
            if (restVao != 0) GL30.glDeleteVertexArrays(restVao);
            if (copiesVbo != 0) GL15.glDeleteBuffers(copiesVbo);
            drawVao = 0;
            restVao = 0;
            copiesVbo = 0;
            GL15.glDeleteBuffers(restVbo);
        }
        //?}

        boolean displaced() {
            return displaced;
        }

        void endFrame() {
            slots.endFrame();
            displaced = false;
        }

        // Its GPU memory: the rest vertices, a weight and a code a vertex, and every displaced copy.
        long bytes() {
            return (long) vertexCount * (stride * (1L + copyCount()) + 8L);
        }

        boolean isClosed() {
            return closed;
        }

        // The program reads the rest vertices as whole words, a run of vertices at a time.
        private int feedbackVao(Program program) {
            if (feedbackVao != 0) return feedbackVao;
            int array = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(array);
            int groupBytes = program.group * stride;
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, restBuffer());
            for (int attribute = 0; attribute < program.wordAttributes; attribute++) {
                int size = Math.min(4, program.words - attribute * 4);
                GL20.glEnableVertexAttribArray(attribute);
                GL30.glVertexAttribIPointer(attribute, size, GL11.GL_UNSIGNED_INT, groupBytes, attribute * 16L);
            }
            int weight = program.wordAttributes;
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, weightBuffer);
            GL20.glEnableVertexAttribArray(weight);
            GL20.glVertexAttribPointer(weight, program.group, GL11.GL_FLOAT, false, program.group * 4, 0L);
            int code = program.wordAttributes + 1;
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, codeBuffer);
            GL20.glEnableVertexAttribArray(code);
            GL30.glVertexAttribIPointer(code, program.group, GL11.GL_INT, program.group * 4, 0L);
            feedbackVao = array;
            return array;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (feedbackVao != 0) GL30.glDeleteVertexArrays(feedbackVao);
            if (weightBuffer != 0) GL15.glDeleteBuffers(weightBuffer);
            if (codeBuffer != 0) GL15.glDeleteBuffers(codeBuffer);
            feedbackVao = 0;
            closeVertices();
        }
    }

    //? if >=1.21.11 {
    /*static Source create(
            java.util.function.IntFunction<dev.armadeus.armalib.render.RetainedMesh> uploader,
            float[] weights, int[] codes, int stride, int positionOffset, int normalOffset) {
        dev.armadeus.armalib.render.RetainedMesh rest = uploader.apply(1);
        if (!fits(rest.vertexCount(), stride, weights, codes) || rest.glVertexBuffer() == 0) {
            rest.close();
            return null;
        }
        return new Source(rest, staticBuffer(weights), staticBuffer(codes), stride, positionOffset, normalOffset,
                uploader);
    }
    *///?} else {
    static Source create(MeshData mesh, float[] weights, int[] codes) {
        VertexFormat format = mesh.drawState().format();
        //? if >=1.21 {
        int positionOffset = format.getOffset(VertexFormatElement.POSITION);
        int normalOffset = format.getOffset(VertexFormatElement.NORMAL);
        //?} else {
        /*int positionOffset = offsetOf(format, com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION);
        int normalOffset = offsetOfOptional(format, com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL);
        *///?}
        int vertexCount = mesh.drawState().vertexCount();
        if (!fits(vertexCount, format.getVertexSize(), weights, codes)) return null;
        return new Source(staticBuffer(mesh.vertexBuffer()), staticBuffer(weights), staticBuffer(codes), vertexCount,
                format, positionOffset, normalOffset);
    }

    private static void setupElement(VertexFormatElement element, int index, int offset, int stride) {
        //? if >=1.21 {
        int count = element.count();
        switch (element.type()) {
        //?} else {
        /*int count = element.getCount();
        switch (element.getType()) {
        *///?}
            case FLOAT -> GL20.glVertexAttribPointer(index, count, GL11.GL_FLOAT, false, stride, offset);
            case UBYTE -> GL20.glVertexAttribPointer(index, count, GL11.GL_UNSIGNED_BYTE, true, stride, offset);
            case BYTE -> GL20.glVertexAttribPointer(index, count, GL11.GL_BYTE, true, stride, offset);
            case USHORT -> GL30.glVertexAttribIPointer(index, count, GL11.GL_UNSIGNED_SHORT, stride, offset);
            case SHORT -> GL30.glVertexAttribIPointer(index, count, GL11.GL_SHORT, stride, offset);
            case UINT -> GL30.glVertexAttribIPointer(index, count, GL11.GL_UNSIGNED_INT, stride, offset);
            case INT -> GL30.glVertexAttribIPointer(index, count, GL11.GL_INT, stride, offset);
        }
    }

    //? if <1.21 {
    /*private static int offsetOf(VertexFormat format, VertexFormatElement element) {
        int offset = offsetOfOptional(format, element);
        if (offset < 0) throw new IllegalArgumentException("no " + element + " in " + format);
        return offset;
    }

    private static int offsetOfOptional(VertexFormat format, VertexFormatElement element) {
        int offset = 0;
        for (VertexFormatElement e : format.getElements()) {
            if (e.equals(element)) return offset;
            offset += e.getByteSize();
        }
        return -1;
    }
    *///?}

    static void bindForDraw(Source source, int slot, boolean displaced) {
        GL30.glBindVertexArray(displaced ? source.drawVao() : source.restVao());
    }

    static int baseVertex(Source source, int slot, boolean displaced) {
        return displaced ? slot * source.vertexCount : 0;
    }

    static void drawElementsBaseVertex(int glMode, int indexCount, int glIndexType, int baseVertex) {
        GL32.glDrawElementsBaseVertex(glMode, indexCount, glIndexType, 0L, baseVertex);
    }

    static void unbind() {
        GL30.glBindVertexArray(0);
        com.mojang.blaze3d.vertex.BufferUploader.invalidate();
        RenderSystem.assertOnRenderThread();
    }
    //?}

    static int group(int stride) {
        return stride % 4 == 0 ? 1 : stride % 2 == 0 ? 2 : 4;
    }

    // The program moves whole runs of vertices, so a mesh it takes holds whole runs and a weight and code for each.
    private static boolean fits(int vertexCount, int stride, float[] weights, int[] codes) {
        return vertexCount == weights.length && vertexCount == codes.length && vertexCount % group(stride) == 0;
    }

    private static int staticBuffer(float[] values) {
        ByteBuffer data = MemoryUtil.memAlloc(values.length * Float.BYTES);
        try {
            data.asFloatBuffer().put(values);
            return staticBuffer(data);
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    private static int staticBuffer(int[] values) {
        ByteBuffer data = MemoryUtil.memAlloc(values.length * Integer.BYTES);
        try {
            data.asIntBuffer().put(values);
            return staticBuffer(data);
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    private static int staticBuffer(ByteBuffer data) {
        int previous = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int buffer = GL15.glGenBuffers();
        try {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, data, GL15.GL_STATIC_DRAW);
        } finally {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
        }
        return buffer;
    }

    static void displaceAll(List<Source> sources) {
        if (!isUsable()) return;
        int program0 = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int vertexArray0 = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int arrayBuffer0 = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int feedbackBuffer0 = GL11.glGetInteger(GL30.GL_TRANSFORM_FEEDBACK_BUFFER_BINDING);
        boolean discarding0 = GL11.glIsEnabled(GL30.GL_RASTERIZER_DISCARD);
        boolean feedbackBegun = false;
        try {
            GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
            for (Source source : sources) {
                if (source.closed || source.slots.used() == 0) continue;
                int target = source.copiesBuffer();
                if (target == 0 || source.restBuffer() == 0) continue;
                Program program = program(source.stride, source.positionOffset, source.normalOffset);
                if (program == null) {
                    usable = false;
                    return;
                }
                GL20.glUseProgram(program.id);
                GL30.glBindVertexArray(source.feedbackVao(program));
                int points = source.vertexCount / program.group;
                long copyBytes = (long) source.vertexCount * source.stride;
                for (int base = 0; base < source.slots.used(); base += TRAVELS_PER_DRAW) {
                    int count = Math.min(TRAVELS_PER_DRAW, source.slots.used() - base);
                    TRAVEL_UPLOAD.clear();
                    TRAVEL_UPLOAD.put(source.slots.travels(), base, count).flip();
                    GL20.glUniform1fv(program.travel, TRAVEL_UPLOAD);
                    GL30.glBindBufferRange(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, target,
                            base * copyBytes, count * copyBytes);
                    GL30.glBeginTransformFeedback(GL11.GL_POINTS);
                    feedbackBegun = true;
                    GL31.glDrawArraysInstanced(GL11.GL_POINTS, 0, points, count);
                    GL30.glEndTransformFeedback();
                    feedbackBegun = false;
                }
                source.displaced = true;
            }
            if (!loggedFirstPass) {
                loggedFirstPass = true;
                StaticMesh.LOGGER.info("Soundstage: driver suspension displaced by transform feedback under a shader "
                        + "pack; the pack's program draws it");
            }
        } catch (Throwable t) {
            usable = false;
            for (Source source : sources) source.displaced = false;
            StaticMesh.LOGGER.warn("Soundstage: transform feedback failed; the driver suspension is drawn at rest "
                    + "under a shader pack for the rest of the session", t);
        } finally {
            if (feedbackBegun) GL30.glEndTransformFeedback();
            if (!discarding0) GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
            GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
            GL15.glBindBuffer(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, feedbackBuffer0);
            GL30.glBindVertexArray(vertexArray0);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer0);
            GL20.glUseProgram(program0);
        }
    }

    private record Program(int id, int travel, int group, int words, int wordAttributes) {}

    private static Program program(int stride, int positionOffset, int normalOffset) {
        long key = ((long) stride << 32) | ((positionOffset & 0xFFFFL) << 16) | (normalOffset & 0xFFFFL);
        Program program = PROGRAMS.get(key);
        if (program == null && !PROGRAMS.containsKey(key)) {
            program = build(stride, positionOffset, normalOffset);
            PROGRAMS.put(key, program);
        }
        return program;
    }

    private static Program build(int stride, int positionOffset, int normalOffset) {
        int group = group(stride);
        int words = group * stride / 4;
        int wordAttributes = (words + 3) / 4;
        if (wordAttributes + 2 > 16 || words > 64) {
            StaticMesh.LOGGER.warn("Soundstage: a {}-byte vertex is too wide for the displacement pass", stride);
            return null;
        }
        String source = source(group, stride, positionOffset, normalOffset, words, wordAttributes);
        int shader = 0;
        int id = 0;
        try {
            shader = GL20.glCreateShader(GL20.GL_VERTEX_SHADER);
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                StaticMesh.LOGGER.warn("Soundstage: the displacement pass failed to compile: {}",
                        GL20.glGetShaderInfoLog(shader));
                return null;
            }
            id = GL20.glCreateProgram();
            GL20.glAttachShader(id, shader);
            for (int attribute = 0; attribute < wordAttributes; attribute++) {
                GL20.glBindAttribLocation(id, attribute, "aWords" + attribute);
            }
            GL20.glBindAttribLocation(id, wordAttributes, "aWeight");
            GL20.glBindAttribLocation(id, wordAttributes + 1, "aCode");
            CharSequence[] varyings = new CharSequence[wordAttributes];
            for (int attribute = 0; attribute < wordAttributes; attribute++) varyings[attribute] = "oWords" + attribute;
            GL30.glTransformFeedbackVaryings(id, varyings, GL30.GL_INTERLEAVED_ATTRIBS);
            GL20.glLinkProgram(id);
            if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                StaticMesh.LOGGER.warn("Soundstage: the displacement pass failed to link: {}",
                        GL20.glGetProgramInfoLog(id));
                GL20.glDeleteProgram(id);
                return null;
            }
            int travel = GL20.glGetUniformLocation(id, "Travel");
            StaticMesh.LOGGER.info("Soundstage: displacement pass ready for {}-byte vertices, Position at {}, "
                    + "Normal at {} ({} a run, {} words; program {})",
                    stride, positionOffset, normalOffset, group, words, id);
            return new Program(id, travel, group, words, wordAttributes);
        } catch (Throwable t) {
            StaticMesh.LOGGER.warn("Soundstage: the displacement pass is unavailable", t);
            if (id != 0) GL20.glDeleteProgram(id);
            return null;
        } finally {
            if (shader != 0) GL20.glDeleteShader(shader);
        }
    }

    private static String source(int group, int stride, int positionOffset, int normalOffset,
                                 int words, int wordAttributes) {
        StringBuilder glsl = new StringBuilder("#version 330 core\n\n");
        for (int attribute = 0; attribute < wordAttributes; attribute++) {
            glsl.append("in ").append(uintType(Math.min(4, words - attribute * 4))).append(" aWords").append(attribute)
                    .append(";\n");
        }
        glsl.append("in ").append(group == 1 ? "float" : "vec" + group).append(" aWeight;\n");
        glsl.append("in ").append(group == 1 ? "int" : "ivec" + group).append(" aCode;\n");
        glsl.append("uniform float Travel[").append(TRAVELS_PER_DRAW).append("];\n");
        for (int attribute = 0; attribute < wordAttributes; attribute++) {
            glsl.append("flat out ").append(uintType(Math.min(4, words - attribute * 4))).append(" oWords")
                    .append(attribute).append(";\n");
        }
        SuspensionGlsl.appendPrelude(glsl);
        glsl.append("void main() {\n    uint w[").append(words).append("];\n");
        for (int word = 0; word < words; word++) {
            glsl.append("    w[").append(word).append("] = aWords").append(word / 4).append(component(words, word))
                    .append(";\n");
        }
        glsl.append("    float travel = Travel[gl_InstanceID];\n");
        glsl.append("    if (abs(travel) >= 1e-6) {\n");
        for (int vertex = 0; vertex < group; vertex++) {
            int base = vertex * stride;
            int px = base + positionOffset;
            int py = px + 4;
            int pz = px + 8;
            String weight = group == 1 ? "aWeight" : "aWeight." + "xyzw".charAt(vertex);
            String code = group == 1 ? "aCode" : "aCode." + "xyzw".charAt(vertex);
            glsl.append("        {\n");
            glsl.append("            float weight = ").append(weight).append(";\n");
            glsl.append("            int code = ").append(code).append(";\n");
            glsl.append("            if (code >= SURROUND_CODE_BASE || weight != 0.0 || code == SPIDER_CODE) {\n");
            glsl.append("                vec3 pos = vec3(")
                    .append(readFloat(px)).append(", ")
                    .append(readFloat(py)).append(", ")
                    .append(readFloat(pz)).append(");\n");
            if (normalOffset >= 0) {
                int nBase = base + normalOffset;
                glsl.append("                vec3 normal = vec3(")
                        .append(readByte(nBase)).append(", ")
                        .append(readByte(nBase + 1)).append(", ")
                        .append(readByte(nBase + 2)).append(");\n");
            } else {
                glsl.append("                vec3 normal = vec3(0.0, 0.0, -1.0);\n");
            }
            glsl.append("                moveSuspension(pos, normal, weight, code, travel);\n");
            glsl.append("                if (code >= SURROUND_CODE_BASE) {\n");
            writeFloat(glsl, "                    ", px, "pos.x");
            writeFloat(glsl, "                    ", py, "pos.y");
            glsl.append("                }\n");
            writeFloat(glsl, "                ", pz, "pos.z");
            if (normalOffset >= 0) {
                int nBase = base + normalOffset;
                glsl.append("                if (code >= SURROUND_CODE_BASE || code == SPIDER_CODE) {\n");
                writeByte(glsl, "                    ", nBase, "normal.x");
                writeByte(glsl, "                    ", nBase + 1, "normal.y");
                writeByte(glsl, "                    ", nBase + 2, "normal.z");
                glsl.append("                }\n");
            }
            glsl.append("            }\n");
            glsl.append("        }\n");
        }
        glsl.append("    }\n");
        for (int attribute = 0; attribute < wordAttributes; attribute++) {
            int size = Math.min(4, words - attribute * 4);
            glsl.append("    oWords").append(attribute).append(" = ").append(uintType(size)).append("(");
            for (int i = 0; i < size; i++) {
                if (i > 0) glsl.append(", ");
                glsl.append("w[").append(attribute * 4 + i).append("]");
            }
            glsl.append(");\n");
        }
        glsl.append("}\n");
        return glsl.toString();
    }

    private static String readFloat(int at) {
        int word = at / 4;
        int shift = (at % 4) * 8;
        if (shift == 0) return "uintBitsToFloat(w[" + word + "])";
        return "uintBitsToFloat((w[" + word + "] >> " + shift + "u) | (w[" + (word + 1) + "] << " + (32 - shift)
                + "u))";
    }

    private static void writeFloat(StringBuilder glsl, String indent, int at, String expr) {
        int word = at / 4;
        int shift = (at % 4) * 8;
        if (shift == 0) {
            glsl.append(indent).append("w[").append(word).append("] = floatBitsToUint(").append(expr).append(");\n");
            return;
        }
        String low = "((1u << " + shift + "u) - 1u)";
        glsl.append(indent).append("{ uint moved = floatBitsToUint(").append(expr).append("); ");
        glsl.append("w[").append(word).append("] = (w[").append(word).append("] & ").append(low)
                .append(") | (moved << ").append(shift).append("u); ");
        glsl.append("w[").append(word + 1).append("] = (w[").append(word + 1).append("] & ~").append(low)
                .append(") | (moved >> ").append(32 - shift).append("u); }\n");
    }

    private static String readByte(int at) {
        return "unpackSByte(w[" + (at / 4) + "], " + ((at % 4) * 8) + "u)";
    }

    private static void writeByte(StringBuilder glsl, String indent, int at, String expr) {
        int word = at / 4;
        int shift = (at % 4) * 8;
        glsl.append(indent).append("w[").append(word).append("] = packSByte(w[").append(word).append("], ")
                .append(shift).append("u, ").append(expr).append(");\n");
    }

    private static String uintType(int size) {
        return size == 1 ? "uint" : "uvec" + size;
    }

    private static String component(int words, int word) {
        int attribute = word / 4;
        int size = Math.min(4, words - attribute * 4);
        return size == 1 ? "" : "." + "xyzw".charAt(word % 4);
    }
}
