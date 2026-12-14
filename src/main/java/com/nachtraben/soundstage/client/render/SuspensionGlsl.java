package com.nachtraben.soundstage.client.render;

import com.nachtraben.soundstage.core.SuspensionGlslSource;
import com.nachtraben.soundstage.core.WooferKinematics;

import java.util.Locale;

final class SuspensionGlsl {
    private SuspensionGlsl() {}

    static void appendPrelude(StringBuilder glsl) {
        glsl.append("\n");
        glsl.append(String.format(Locale.ROOT, "const float SURROUND_OUTER_HALF = %.8f;%n",
                WooferKinematics.SURROUND_OUTER_HALF));
        glsl.append(String.format(Locale.ROOT, "const float SURROUND_OUTER_Z = %.8f;%n",
                WooferKinematics.SURROUND_OUTER_Z));
        glsl.append(String.format(Locale.ROOT, "const float CONE_OUTER_RADIUS = %.8f;%n",
                WooferKinematics.CONE_OUTER_RADIUS));
        glsl.append(String.format(Locale.ROOT, "const float CONE_REST_OUTER_Z = %.8f;%n",
                WooferKinematics.CONE_REST_OUTER_Z));
        glsl.append(String.format(Locale.ROOT, "const float SURROUND_LENGTH = %.8f;%n",
                WooferKinematics.SURROUND_LENGTH));
        glsl.append(String.format(Locale.ROOT, "const float REST_THETA = %.8f;%n",
                WooferKinematics.REST_THETA));
        glsl.append(String.format(Locale.ROOT, "const float REST_RADIUS = %.8f;%n",
                WooferKinematics.REST_RADIUS));
        glsl.append(String.format(Locale.ROOT, "const vec2 REST_CENTRE = vec2(%.8f, %.8f);%n",
                WooferKinematics.REST_CENTRE_R, WooferKinematics.REST_CENTRE_Z));
        glsl.append(String.format(Locale.ROOT, "const vec2 REST_U = vec2(%.8f, %.8f);%n",
                WooferKinematics.REST_U_R, WooferKinematics.REST_U_Z));
        glsl.append(String.format(Locale.ROOT, "const vec2 REST_P = vec2(%.8f, %.8f);%n",
                WooferKinematics.REST_P_R, WooferKinematics.REST_P_Z));
        glsl.append(String.format(Locale.ROOT, "const float OUTLINE_STRAIGHT = %.8f;%n",
                WooferKinematics.OUTLINE_STRAIGHT));
        glsl.append(String.format(Locale.ROOT, "const float SPIDER_SPAN = %.8f;%n",
                WooferKinematics.SPIDER_SPAN));
        glsl.append(String.format(Locale.ROOT, "const int SPIDER_CODE = %d;%n", WooferKinematics.SPIDER_CODE));
        glsl.append(String.format(Locale.ROOT, "const int SURROUND_CODE_BASE = %d;%n",
                WooferKinematics.SURROUND_CODE_BASE));
        glsl.append(String.format(Locale.ROOT, "const int ROUND_SURROUND_CODE_BASE = %d;%n",
                WooferKinematics.ROUND_SURROUND_CODE_BASE));
        glsl.append(String.format(Locale.ROOT, "const int SURROUND_CODE_STEPS = %d;%n%n",
                WooferKinematics.SURROUND_CODE_STEPS));
        glsl.append(SuspensionGlslSource.FUNCTIONS).append("\n");
        glsl.append("float unpackSByte(uint word, uint shift) {\n");
        glsl.append("    int b = int((word >> shift) & 255u);\n");
        glsl.append("    return float(b >= 128 ? b - 256 : b) / 127.0;\n");
        glsl.append("}\n\n");
        glsl.append("uint packSByte(uint word, uint shift, float v) {\n");
        glsl.append("    uint b = uint(int(round(clamp(v, -1.0, 1.0) * 127.0)) & 255);\n");
        glsl.append("    return (word & ~(255u << shift)) | (b << shift);\n");
        glsl.append("}\n\n");
    }
}
