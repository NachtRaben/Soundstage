package com.nachtraben.soundstage.core;

// The suspension's kinematics in GLSL, once: the feedback program is built from it, and every vertex stage carries it.
public final class SuspensionGlslSource {
    public static final String FUNCTIONS = """
            float rollHalfAngle(float k) {
                float t = sqrt(6.0 * (1.0 - k));
                for (int i = 0; i < 5; i++) {
                    float f = sin(t) / t - k;
                    float df = (t * cos(t) - sin(t)) / (t * t);
                    t = clamp(t - f / df, 1e-3, 3.1);
                }
                return t;
            }

            vec4 surroundRoll(float moving, float s) {
                vec2 a = vec2(SURROUND_OUTER_HALF, SURROUND_OUTER_Z);
                vec2 chord = vec2(CONE_OUTER_RADIUS, CONE_REST_OUTER_Z + moving) - a;
                float c = length(chord);
                vec2 u = chord / c;
                vec2 p = vec2(-u.y, u.x);
                float k = c / SURROUND_LENGTH;
                if (k >= 0.9999) return vec4(a + chord * s, p);
                float theta = rollHalfAngle(k);
                float radius = c / (2.0 * sin(theta));
                vec2 centre = a + chord * 0.5 - p * radius * cos(theta);
                float phi = theta * (2.0 * s - 1.0);
                vec2 n = sin(phi) * u + cos(phi) * p;
                return vec4(centre + radius * n, n);
            }

            void moveSuspension(inout vec3 pos, inout vec3 normal, float weight, int code, float moving) {
                if (code >= SURROUND_CODE_BASE) {
                    bool circular = code >= ROUND_SURROUND_CODE_BASE;
                    int codeStep = code - (circular ? ROUND_SURROUND_CODE_BASE : SURROUND_CODE_BASE);
                    float s = float(codeStep) / float(SURROUND_CODE_STEPS);
                    float restPhi = REST_THETA * (2.0 * s - 1.0);
                    vec2 restN = sin(restPhi) * REST_U + cos(restPhi) * REST_P;
                    vec2 rest = REST_CENTRE + REST_RADIUS * restN;
                    vec4 live = surroundRoll(moving, s);
                    vec2 outline = pos.xy / rest.x;
                    vec2 across = circular ? outline : outline - clamp(outline, -OUTLINE_STRAIGHT, OUTLINE_STRAIGHT);
                    across = length(across) < 1e-6 ? normalize(outline) : normalize(across);
                    vec2 tangent = vec2(-across.y, across.x);
                    float ribSin = dot(normal.xy, tangent);
                    float ribSlope = ribSin * inversesqrt(max(1e-4, 1.0 - ribSin * ribSin));
                    float side = normal.z > 0.0 ? -1.0 : 1.0;
                    pos.xy *= live.x / rest.x;
                    pos.z += live.y - rest.y;
                    normal = normalize(side * vec3(across * live.z, live.w) + vec3(tangent * ribSlope, 0.0));
                    return;
                }
                pos.z += weight * moving;
                if (code == SPIDER_CODE && abs(normal.z) > 1e-4) {
                    vec2 radial = length(pos.xy) < 1e-6 ? vec2(0.0) : normalize(pos.xy);
                    float slope = -dot(normal.xy, radial) / normal.z - moving / SPIDER_SPAN;
                    float side = normal.z > 0.0 ? -1.0 : 1.0;
                    normal = side * normalize(vec3(radial * slope, -1.0));
                }
            }
            """;

    private SuspensionGlslSource() {}
}
